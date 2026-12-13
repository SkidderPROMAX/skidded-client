//! Download engine: bounded concurrency (semaphore), cancellation (token), per-file resume across retries, integrity
//! check after the write, atomic placement. The final path never holds a partial file and a failed or cancelled
//! download leaves no `.part` behind.

use crate::error::{Error, Result};
use crate::events::{Event, Reporter};
use futures_util::StreamExt;
use serde::de::DeserializeOwned;
use sha1::Sha1;
use sha2::{Digest, Sha256, Sha512};
use std::io::Read;
use std::path::{Path, PathBuf};
use std::sync::atomic::{AtomicU32, AtomicU64, Ordering::Relaxed};
use std::sync::Arc;
use std::time::{Duration, Instant};
use tokio::io::AsyncWriteExt;
use tokio::sync::Semaphore;
use tokio::task::JoinSet;
use tokio_util::sync::CancellationToken;

const ATTEMPTS: u32 = 3;
const REPORT_EVERY: Duration = Duration::from_millis(120);

/// What a finished file must look like. Every field is optional; whatever is present is checked.
#[derive(Debug, Clone, Default)]
pub struct Expect {
    pub sha1: Option<String>,
    pub sha256: Option<String>,
    pub sha512: Option<String>,
    pub size: Option<u64>,
}

impl Expect {
    pub fn sha1(hash: &str, size: Option<u64>) -> Self {
        Expect { sha1: Some(hash.to_ascii_lowercase()), size, ..Default::default() }
    }
    pub fn sha256(hash: &str, size: Option<u64>) -> Self {
        Expect { sha256: Some(hash.to_ascii_lowercase()), size, ..Default::default() }
    }
    pub fn sha512(hash: &str, size: Option<u64>) -> Self {
        Expect { sha512: Some(hash.to_ascii_lowercase()), size, ..Default::default() }
    }

    /// Checks `path` against every expectation. `Ok(None)` means it matches, `Ok(Some(reason))` that it does not.
    pub fn check(&self, path: &Path) -> std::io::Result<Option<(String, String)>> {
        let meta = std::fs::metadata(path)?;
        if let Some(size) = self.size {
            if meta.len() != size {
                return Ok(Some((format!("{size} bytes"), format!("{} bytes", meta.len()))));
            }
        }
        let want = [("sha1", &self.sha1), ("sha256", &self.sha256), ("sha512", &self.sha512)];
        if want.iter().all(|(_, h)| h.is_none()) {
            return Ok(None);
        }
        let mut f = std::fs::File::open(path)?;
        let (mut a, mut b, mut c) = (Sha1::new(), Sha256::new(), Sha512::new());
        let mut buf = vec![0u8; 64 * 1024];
        loop {
            let n = f.read(&mut buf)?;
            if n == 0 {
                break;
            }
            if self.sha1.is_some() {
                sha1::Digest::update(&mut a, &buf[..n]);
            }
            if self.sha256.is_some() {
                b.update(&buf[..n]);
            }
            if self.sha512.is_some() {
                c.update(&buf[..n]);
            }
        }
        let got = [hex::encode(sha1::Digest::finalize(a)), hex::encode(b.finalize()), hex::encode(c.finalize())];
        for (i, (name, expected)) in want.iter().enumerate() {
            if let Some(e) = expected {
                if !e.eq_ignore_ascii_case(&got[i]) {
                    return Ok(Some((format!("{name} {e}"), format!("{name} {}", got[i]))));
                }
            }
        }
        Ok(None)
    }
}

#[derive(Debug, Clone)]
pub struct Job {
    pub url: String,
    pub dest: PathBuf,
    pub expect: Expect,
    pub label: String,
}

fn part_path(dest: &Path) -> PathBuf {
    let mut p = dest.as_os_str().to_owned();
    p.push(".part");
    PathBuf::from(p)
}

#[derive(Default)]
struct Tally {
    done: AtomicU64,
    total: AtomicU64,
    files_done: AtomicU32,
    files_total: AtomicU32,
}

#[derive(Clone)]
pub struct Fetcher {
    client: reqwest::Client,
    sem: Arc<Semaphore>,
    cancel: CancellationToken,
    rep: Reporter,
    next_id: Arc<AtomicU64>,
    tally: Arc<Tally>,
}

/// Installs the process-wide TLS crypto provider (ring) once. reqwest is built with `rustls-no-provider`.
#[allow(deprecated)] // the ring provider has no post-quantum key exchange; acceptable for metadata and game files
pub fn init_tls() {
    let _ = rustls::crypto::ring::default_provider().install_default();
}

impl Fetcher {
    pub fn new(concurrency: usize, cancel: CancellationToken, rep: Reporter) -> Result<Self> {
        init_tls();
        let client = reqwest::Client::builder()
            .user_agent(concat!("skidded-launcher/", env!("CARGO_PKG_VERSION")))
            .connect_timeout(Duration::from_secs(20))
            .read_timeout(Duration::from_secs(30))
            .build()
            .map_err(|e| Error::Net { url: "(client setup)".into(), source: e })?;
        Ok(Fetcher {
            client,
            sem: Arc::new(Semaphore::new(concurrency.max(1))),
            cancel,
            rep,
            next_id: Arc::new(AtomicU64::new(1)),
            tally: Arc::new(Tally::default()),
        })
    }

    pub fn cancel_token(&self) -> &CancellationToken {
        &self.cancel
    }

    /// Declares work for the overall progress bar.
    pub fn plan(&self, bytes: u64, files: u32) {
        self.tally.total.fetch_add(bytes, Relaxed);
        self.tally.files_total.fetch_add(files, Relaxed);
        self.overall();
    }

    fn overall(&self) {
        self.rep.send(Event::Overall {
            done: self.tally.done.load(Relaxed),
            total: self.tally.total.load(Relaxed),
            files_done: self.tally.files_done.load(Relaxed),
            files_total: self.tally.files_total.load(Relaxed),
        });
    }

    /// Small metadata documents (manifests, profiles). No semaphore: they are few and gate everything else.
    pub async fn get_bytes(&self, url: &str) -> Result<Vec<u8>> {
        let mut last = None;
        for attempt in 0..ATTEMPTS {
            if attempt > 0 {
                self.pause(attempt).await?;
            }
            let fut = async {
                let resp = self.client.get(url).send().await.map_err(|e| Error::Net { url: url.into(), source: e })?;
                let status = resp.status();
                if !status.is_success() {
                    return Err(Error::Http { status: status.as_u16(), url: url.into() });
                }
                resp.bytes().await.map(|b| b.to_vec()).map_err(|e| Error::Net { url: url.into(), source: e })
            };
            match tokio::select! { _ = self.cancel.cancelled() => Err(Error::Cancelled), r = fut => r } {
                Ok(b) => return Ok(b),
                Err(e) if e.transient() => {
                    tracing::warn!("{e} (attempt {}/{ATTEMPTS})", attempt + 1);
                    last = Some(e);
                }
                Err(e) => return Err(e),
            }
        }
        Err(last.unwrap_or(Error::Cancelled))
    }

    pub async fn get_json<T: DeserializeOwned>(&self, url: &str) -> Result<T> {
        let bytes = self.get_bytes(url).await?;
        serde_json::from_slice(&bytes).map_err(|e| Error::json(url, e))
    }

    async fn pause(&self, attempt: u32) -> Result<()> {
        let wait = Duration::from_millis(400 * 2u64.pow(attempt));
        tokio::select! { _ = self.cancel.cancelled() => Err(Error::Cancelled), _ = tokio::time::sleep(wait) => Ok(()) }
    }

    /// Downloads one file (skipped when it already verifies). Bounded by the semaphore, interruptible.
    pub async fn get(&self, job: Job) -> Result<()> {
        let _permit = tokio::select! {
            _ = self.cancel.cancelled() => return Err(Error::Cancelled),
            p = self.sem.clone().acquire_owned() => p.map_err(|_| Error::Cancelled)?,
        };
        let id = self.next_id.fetch_add(1, Relaxed);
        let part = part_path(&job.dest);
        let result = tokio::select! {
            _ = self.cancel.cancelled() => Err(Error::Cancelled),
            r = self.get_inner(id, &job, &part) => r,
        };
        if result.is_err() {
            let _ = tokio::fs::remove_file(&part).await;
        }
        self.rep.send(Event::FileDone { id });
        if result.is_ok() {
            self.tally.files_done.fetch_add(1, Relaxed);
            self.overall();
        }
        result
    }

    async fn already_good(job: &Job) -> bool {
        let (dest, expect) = (job.dest.clone(), job.expect.clone());
        tokio::task::spawn_blocking(move || dest.is_file() && matches!(expect.check(&dest), Ok(None))).await.unwrap_or(false)
    }

    async fn get_inner(&self, id: u64, job: &Job, part: &Path) -> Result<()> {
        if Self::already_good(job).await {
            self.tally.done.fetch_add(job.expect.size.unwrap_or(0), Relaxed);
            return Ok(());
        }
        if let Some(parent) = job.dest.parent() {
            tokio::fs::create_dir_all(parent).await.map_err(|e| Error::io(parent, e))?;
        }
        self.rep.send(Event::FileStart { id, label: job.label.clone(), total: job.expect.size });
        let mut counted = 0u64; // bytes of this file already added to the overall tally (only when its size is declared)
        let mut last = None;
        for attempt in 0..ATTEMPTS {
            if attempt > 0 {
                self.pause(attempt).await?;
            }
            match self.attempt(id, job, part, &mut counted).await {
                Ok(()) => return Ok(()),
                Err(e) if e.transient() => {
                    tracing::warn!("{}: {e} (attempt {}/{ATTEMPTS})", job.label, attempt + 1);
                    last = Some(e);
                }
                Err(e) => return Err(e),
            }
        }
        Err(last.unwrap_or(Error::Cancelled))
    }

    async fn attempt(&self, id: u64, job: &Job, part: &Path, counted: &mut u64) -> Result<()> {
        let mut offset = tokio::fs::metadata(part).await.map(|m| m.len()).unwrap_or(0);
        let mut req = self.client.get(&job.url);
        if offset > 0 {
            req = req.header(reqwest::header::RANGE, format!("bytes={offset}-"));
        }
        let resp = req.send().await.map_err(|e| Error::Net { url: job.url.clone(), source: e })?;
        let status = resp.status().as_u16();
        let append = match status {
            206 => true,
            200 => false,
            416 => {
                // The part is longer than the file or the range is stale: start over.
                let _ = tokio::fs::remove_file(part).await;
                return Err(Error::Http { status, url: job.url.clone() }.into_retry());
            }
            _ => return Err(Error::Http { status, url: job.url.clone() }),
        };
        if !append {
            offset = 0;
        }
        let mut file = if append { tokio::fs::OpenOptions::new().append(true).open(part).await } else { tokio::fs::File::create(part).await }
            .map_err(|e| Error::io(part, e))?;
        if job.expect.size.is_some() {
            if *counted > offset {
                self.tally.done.fetch_sub(*counted - offset, Relaxed);
                *counted = offset;
            } else if offset > *counted {
                self.tally.done.fetch_add(offset - *counted, Relaxed);
                *counted = offset;
            }
        }
        let mut received = offset;
        let mut stream = resp.bytes_stream();
        let mut since = Instant::now();
        while let Some(chunk) = stream.next().await {
            let chunk = chunk.map_err(|e| Error::Net { url: job.url.clone(), source: e })?;
            file.write_all(&chunk).await.map_err(|e| Error::io(part, e))?;
            received += chunk.len() as u64;
            if job.expect.size.is_some() {
                self.tally.done.fetch_add(chunk.len() as u64, Relaxed);
                *counted += chunk.len() as u64;
            }
            if since.elapsed() >= REPORT_EVERY {
                since = Instant::now();
                self.rep.send(Event::FileBytes { id, bytes: received });
                self.overall();
            }
        }
        file.flush().await.map_err(|e| Error::io(part, e))?;
        drop(file);
        self.rep.send(Event::FileBytes { id, bytes: received });
        let (p, expect) = (part.to_path_buf(), job.expect.clone());
        let verdict = tokio::task::spawn_blocking(move || expect.check(&p)).await.map_err(|e| Error::msg(format!("verification task failed: {e}")))?;
        match verdict.map_err(|e| Error::io(part, e))? {
            None => {}
            Some((expected, actual)) => {
                let _ = tokio::fs::remove_file(part).await;
                self.tally.done.fetch_sub(*counted, Relaxed);
                *counted = 0;
                return Err(Error::Checksum { file: job.label.clone(), expected, actual });
            }
        }
        // An antivirus or indexer may hold the fresh file for a moment (Windows sharing violation, os error 32).
        for attempt in 1.. {
            match tokio::fs::rename(part, &job.dest).await {
                Ok(()) => break,
                Err(e) if attempt < 6 && (e.kind() == std::io::ErrorKind::PermissionDenied || (cfg!(windows) && e.raw_os_error() == Some(32))) => {
                    tokio::time::sleep(Duration::from_millis(200)).await
                }
                Err(e) => return Err(Error::io(&job.dest, e)),
            }
        }
        Ok(())
    }

    /// Runs every job; the first real error cancels the rest and is the one returned.
    pub async fn run_all(&self, jobs: Vec<Job>) -> Result<()> {
        let mut set = JoinSet::new();
        for job in jobs {
            let me = self.clone();
            set.spawn(async move { me.get(job).await });
        }
        let mut first: Option<Error> = None;
        while let Some(joined) = set.join_next().await {
            let outcome = joined.unwrap_or_else(|e| Err(Error::msg(format!("download task failed: {e}"))));
            if let Err(e) = outcome {
                if first.as_ref().is_none_or(|f| matches!(f, Error::Cancelled)) && !matches!(e, Error::Cancelled) || first.is_none() {
                    first = Some(e);
                }
                self.cancel.cancel();
            }
        }
        first.map_or(Ok(()), Err)
    }
}

impl Error {
    /// A 416 means the stale part was deleted: the next attempt restarts from zero, so it counts as transient.
    fn into_retry(self) -> Error {
        match self {
            Error::Http { status, url } => Error::Http { status: if status == 416 { 503 } else { status }, url },
            other => other,
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use tokio::io::{AsyncReadExt, AsyncWriteExt};
    use tokio::net::TcpListener;

    /// Minimal HTTP/1.1 server: serves `body` for any path, honours `Range: bytes=N-`, can cut the first response short.
    async fn serve(body: Vec<u8>, cut_first_at: Option<usize>) -> String {
        let listener = TcpListener::bind("127.0.0.1:0").await.unwrap();
        let addr = listener.local_addr().unwrap();
        tokio::spawn(async move {
            let mut first = true;
            loop {
                let Ok((mut sock, _)) = listener.accept().await else { return };
                let mut buf = vec![0u8; 4096];
                let n = sock.read(&mut buf).await.unwrap_or(0);
                let req = String::from_utf8_lossy(&buf[..n]).to_lowercase();
                let from = req.lines().find_map(|l| l.strip_prefix("range: bytes=")).and_then(|r| r.trim_end_matches('-').parse::<usize>().ok());
                let (status, data) = match from {
                    Some(o) => ("206 Partial Content", &body[o..]),
                    None => ("200 OK", &body[..]),
                };
                let head = format!("HTTP/1.1 {status}\r\nContent-Length: {}\r\nConnection: close\r\n\r\n", data.len());
                let _ = sock.write_all(head.as_bytes()).await;
                match (first, cut_first_at) {
                    (true, Some(cut)) => {
                        let _ = sock.write_all(&data[..cut.min(data.len())]).await;
                        let _ = sock.shutdown().await; // truncated body: the client sees an error and resumes
                    }
                    _ => {
                        let _ = sock.write_all(data).await;
                    }
                }
                first = false;
            }
        });
        format!("http://{addr}/file.bin")
    }

    fn fetcher() -> Fetcher {
        let (rep, rx) = Reporter::silent();
        std::mem::forget(rx); // keep the channel open for the whole test
        Fetcher::new(4, CancellationToken::new(), rep).unwrap()
    }

    #[tokio::test]
    async fn resumes_after_a_cut_and_verifies_the_hash() {
        let body: Vec<u8> = (0..200_000u32).map(|i| (i % 251) as u8).collect();
        let url = serve(body.clone(), Some(70_000)).await;
        let tmp = tempfile::tempdir().unwrap();
        let dest = tmp.path().join("a/b/file.bin");
        let sha = hex::encode(sha1::Digest::finalize(sha1::Digest::chain_update(Sha1::new(), &body)));
        let job = Job { url, dest: dest.clone(), expect: Expect::sha1(&sha, Some(body.len() as u64)), label: "file.bin".into() };
        fetcher().get(job).await.unwrap();
        assert_eq!(std::fs::read(&dest).unwrap(), body);
        assert!(!part_path(&dest).exists());
    }

    #[tokio::test]
    async fn bad_hash_fails_and_leaves_nothing_behind() {
        let url = serve(vec![7u8; 5000], None).await;
        let tmp = tempfile::tempdir().unwrap();
        let dest = tmp.path().join("file.bin");
        let job = Job { url, dest: dest.clone(), expect: Expect::sha1(&"0".repeat(40), None), label: "file.bin".into() };
        let err = fetcher().get(job).await.unwrap_err();
        assert!(matches!(err, Error::Checksum { .. }), "{err}");
        assert!(!dest.exists() && !part_path(&dest).exists());
    }

    #[tokio::test]
    async fn existing_verified_file_is_not_downloaded_again() {
        let tmp = tempfile::tempdir().unwrap();
        let dest = tmp.path().join("file.bin");
        std::fs::write(&dest, b"hello").unwrap();
        let sha = hex::encode(sha1::Digest::finalize(sha1::Digest::chain_update(Sha1::new(), b"hello")));
        // The URL points nowhere: a request would fail.
        let job = Job { url: "http://127.0.0.1:9/x".into(), dest, expect: Expect::sha1(&sha, Some(5)), label: "x".into() };
        fetcher().get(job).await.unwrap();
    }

    #[tokio::test]
    async fn cancellation_returns_cancelled_and_cleans_up() {
        let tmp = tempfile::tempdir().unwrap();
        let dest = tmp.path().join("file.bin");
        let token = CancellationToken::new();
        token.cancel();
        let (rep, _rx) = Reporter::silent();
        let f = Fetcher::new(2, token, rep).unwrap();
        let job = Job { url: "http://127.0.0.1:9/x".into(), dest: dest.clone(), expect: Expect::default(), label: "x".into() };
        assert!(matches!(f.get(job).await, Err(Error::Cancelled)));
        assert!(!dest.exists() && !part_path(&dest).exists());
    }
}

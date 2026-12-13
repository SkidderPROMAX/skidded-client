//! tracing setup. Events inside a span carrying an `instance` field are written to that instance's own daily-rotating
//! file (`instances/<version>/logs/launcher.<date>`), the rest goes to `logs/launcher.<date>`. Every line is also kept in
//! a bounded in-memory ring that the window shows in its log panel. Nothing is sent anywhere.

use crate::paths::Dirs;
use std::collections::{HashMap, VecDeque};
use std::fmt::Write as _;
use std::io::Write;
use std::sync::{Arc, Mutex};
use tracing::field::{Field, Visit};
use tracing::level_filters::LevelFilter;
use tracing::span::Attributes;
use tracing::{Event, Id, Subscriber};
use tracing_appender::rolling::{RollingFileAppender, Rotation};
use tracing_subscriber::filter::Targets;
use tracing_subscriber::layer::{Context, SubscriberExt};
use tracing_subscriber::registry::LookupSpan;
use tracing_subscriber::util::SubscriberInitExt;
use tracing_subscriber::Layer;

const RING: usize = 2000;
const KEEP_FILES: usize = 7;

pub type Ring = Arc<Mutex<VecDeque<String>>>;

#[derive(Default)]
struct Collect {
    message: String,
    fields: String,
    instance: Option<String>,
}

impl Visit for Collect {
    fn record_debug(&mut self, f: &Field, v: &dyn std::fmt::Debug) {
        match f.name() {
            "message" => {
                let _ = write!(self.message, "{v:?}");
            }
            "instance" => self.instance = Some(format!("{v:?}").trim_matches('"').to_string()),
            name => {
                let _ = write!(self.fields, " {name}={v:?}");
            }
        }
    }
}

struct InstanceName(String);

pub struct Router {
    dirs: Dirs,
    files: Mutex<HashMap<String, RollingFileAppender>>,
    ring: Ring,
}

impl Router {
    fn appender(&self, instance: Option<&str>) -> Option<RollingFileAppender> {
        let dir = match instance {
            Some(v) => self.dirs.instance(v).logs(),
            None => self.dirs.logs(),
        };
        std::fs::create_dir_all(&dir).ok()?;
        RollingFileAppender::builder().rotation(Rotation::DAILY).filename_prefix("launcher").max_log_files(KEEP_FILES).build(dir).ok()
    }

    fn write(&self, instance: Option<&str>, line: &str) {
        let key = instance.unwrap_or("").to_string();
        let Ok(mut files) = self.files.lock() else { return };
        if !files.contains_key(&key) {
            if let Some(a) = self.appender(instance) {
                files.insert(key.clone(), a);
            }
        }
        if let Some(a) = files.get_mut(&key) {
            let _ = writeln!(a, "{line}");
        }
    }
}

pub struct RouterLayer(Arc<Router>);

impl<S: Subscriber + for<'a> LookupSpan<'a>> Layer<S> for RouterLayer {
    fn on_new_span(&self, attrs: &Attributes<'_>, id: &Id, ctx: Context<'_, S>) {
        let mut c = Collect::default();
        attrs.record(&mut c);
        if let (Some(name), Some(span)) = (c.instance, ctx.span(id)) {
            span.extensions_mut().insert(InstanceName(name));
        }
    }

    fn on_event(&self, event: &Event<'_>, ctx: Context<'_, S>) {
        let mut c = Collect::default();
        event.record(&mut c);
        let instance = c
            .instance
            .clone()
            .or_else(|| ctx.event_scope(event).and_then(|scope| scope.from_root().find_map(|s| s.extensions().get::<InstanceName>().map(|n| n.0.clone()))));
        let meta = event.metadata();
        let line = format!("{} {:>5} {}{}", timestamp(), meta.level(), c.message, c.fields);
        self.0.write(instance.as_deref(), &line);
        if let Ok(mut ring) = self.0.ring.lock() {
            if ring.len() >= RING {
                ring.pop_front();
            }
            ring.push_back(format!("{:>5} {}{}", meta.level(), c.message, c.fields));
        }
    }
}

/// UTC wall clock without a time crate: `HH:MM:SS`.
fn timestamp() -> String {
    let secs = std::time::SystemTime::now().duration_since(std::time::UNIX_EPOCH).map(|d| d.as_secs()).unwrap_or(0);
    format!("{:02}:{:02}:{:02}Z", secs / 3600 % 24, secs / 60 % 60, secs % 60)
}

/// Installs the global subscriber (once) and returns the ring the window reads.
pub fn init(dirs: &Dirs) -> Ring {
    let ring: Ring = Arc::new(Mutex::new(VecDeque::new()));
    let router = Arc::new(Router { dirs: dirs.clone(), files: Mutex::new(HashMap::new()), ring: ring.clone() });
    // Our own events at INFO; the HTTP stack (h2, hyper, reqwest, rustls) only when it reports a problem.
    let levels = Targets::new().with_default(LevelFilter::WARN).with_target("skidded_launcher", LevelFilter::INFO);
    let _ = tracing_subscriber::registry().with(RouterLayer(router).with_filter(levels)).try_init();
    ring
}

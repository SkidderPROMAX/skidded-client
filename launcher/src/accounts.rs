//! Offline accounts: a name and a stable UUID. No password, no token, nothing leaves the machine.

use crate::error::{Error, Result};
use crate::paths::{read_json_or_set_aside, write_atomic, Dirs};
use md5::{Digest, Md5};
use serde::{Deserialize, Serialize};

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct Account {
    pub name: String,
    pub uuid: String,
}

#[derive(Debug, Clone, Default, Serialize, Deserialize)]
#[serde(default)]
pub struct Accounts {
    pub accounts: Vec<Account>,
    /// UUID of the selected account.
    pub selected: Option<String>,
}

pub fn valid_name(name: &str) -> bool {
    (3..=16).contains(&name.chars().count()) && name.chars().all(|c| c.is_ascii_alphanumeric() || c == '_')
}

/// Same value as Java `UUID.nameUUIDFromBytes(("OfflinePlayer:" + name).getBytes(UTF_8))`: the UUID an offline-mode server computes.
pub fn offline_uuid(name: &str) -> String {
    let mut h: [u8; 16] = Md5::digest(format!("OfflinePlayer:{name}").as_bytes()).into();
    h[6] = (h[6] & 0x0F) | 0x30;
    h[8] = (h[8] & 0x3F) | 0x80;
    let hex = hex::encode(h);
    format!("{}-{}-{}-{}-{}", &hex[0..8], &hex[8..12], &hex[12..16], &hex[16..20], &hex[20..32])
}

impl Accounts {
    /// A missing file gives no account; a corrupt one is set aside (never overwritten by the next save).
    pub fn load(dirs: &Dirs) -> Accounts {
        let mut a: Accounts = read_json_or_set_aside(&dirs.accounts_file());
        if a.selected.as_ref().is_none_or(|s| !a.accounts.iter().any(|x| &x.uuid == s)) {
            a.selected = a.accounts.first().map(|x| x.uuid.clone());
        }
        a
    }
    pub fn save(&self, dirs: &Dirs) -> Result<()> {
        let json = serde_json::to_vec_pretty(self).map_err(|e| Error::json("accounts", e))?;
        write_atomic(&dirs.accounts_file(), &json)
    }
    /// Adds an account (or selects the existing one with the same name).
    pub fn add(&mut self, name: &str) -> Result<&Account> {
        if !valid_name(name) {
            return Err(Error::msg("A player name has 3 to 16 characters: letters, digits or _."));
        }
        let uuid = offline_uuid(name);
        let i = match self.accounts.iter().position(|a| a.uuid == uuid) {
            Some(i) => i,
            None => {
                self.accounts.push(Account { name: name.to_string(), uuid: uuid.clone() });
                self.accounts.len() - 1
            }
        };
        self.selected = Some(uuid);
        Ok(&self.accounts[i])
    }
    pub fn remove(&mut self, uuid: &str) {
        self.accounts.retain(|a| a.uuid != uuid);
        if self.selected.as_deref() == Some(uuid) {
            self.selected = self.accounts.first().map(|a| a.uuid.clone());
        }
    }
    pub fn current(&self) -> Option<&Account> {
        self.selected.as_ref().and_then(|s| self.accounts.iter().find(|a| &a.uuid == s))
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn offline_uuid_matches_java_name_uuid_from_bytes() {
        // Value an offline-mode vanilla server assigns to "Notch".
        assert_eq!(offline_uuid("Notch"), "b50ad385-829d-3141-a216-7e7d7539ba7f");
        let u = offline_uuid("Skidded");
        assert_eq!(u, offline_uuid("Skidded"));
        assert_eq!(u.as_bytes()[14], b'3');
    }

    #[test]
    fn names_are_validated_and_stored() {
        assert!(valid_name("Abc_123") && !valid_name("ab") && !valid_name("bad name") && !valid_name(&"x".repeat(17)));
        let tmp = tempfile::tempdir().unwrap();
        let dirs = Dirs::at(tmp.path());
        let mut a = Accounts::default();
        assert!(a.add("no").is_err());
        let uuid = a.add("Steve_1").unwrap().uuid.clone();
        a.add("Alex_2").unwrap();
        a.save(&dirs).unwrap();
        let mut b = Accounts::load(&dirs);
        assert_eq!(b.accounts.len(), 2);
        assert_eq!(b.current().map(|x| x.name.as_str()), Some("Alex_2"));
        b.remove(&b.current().unwrap().uuid.clone());
        assert_eq!(b.current().map(|x| x.uuid.clone()), Some(uuid));
        assert!(!std::fs::read_to_string(dirs.accounts_file()).unwrap().to_lowercase().contains("password"));
        std::fs::write(dirs.accounts_file(), "not json").unwrap();
        assert!(Accounts::load(&dirs).accounts.is_empty());
        assert_eq!(std::fs::read_to_string(dirs.accounts_file().with_extension("json.corrupt")).unwrap(), "not json");
    }
}

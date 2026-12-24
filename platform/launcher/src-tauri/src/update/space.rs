//! Preflight for the game volume. No file is changed by this estimate.
use super::{safe, Entry};
use std::{collections::HashSet, fs, os::windows::ffi::OsStrExt, path::Path, ptr};
use windows_sys::Win32::Storage::FileSystem::GetDiskFreeSpaceExW;

const MIB: u64 = 1 << 20;

// The cache and managed files share hard links. Seeds need independent copies.
// Allow extra room for the journal, receipt and filesystem allocation overhead.
fn required(root: &Path, pending: &[Entry], stale: &[Entry]) -> Result<u64, String> {
    let mut bytes = 16 * MIB;
    let mut seen = HashSet::new();
    for entry in pending {
        if seen.insert(&entry.sha256) {
            let path = safe(root, &format!(".recreated/downloads/{}.part", entry.sha256))?;
            let cached = fs::metadata(path).ok().filter(|m| m.is_file() && m.len() <= entry.size)
                .map_or(0, |m| m.len());
            bytes = bytes.saturating_add(entry.size - cached);
        }
        if entry.mode == "seed" {
            bytes = bytes.saturating_add(entry.size);
        }
    }
    for entry in pending.iter().filter(|e| e.mode == "managed").chain(stale) {
        if let Ok(file) = fs::metadata(safe(root, &entry.path)?) {
            bytes = bytes.saturating_add(file.len());
        }
    }
    Ok(bytes)
}

pub(super) fn check(root: &Path, pending: &[Entry], stale: &[Entry]) -> Result<(), String> {
    let path: Vec<u16> = root.as_os_str().encode_wide().chain([0]).collect();
    let mut available = 0;
    // SAFETY: path is NUL terminated and available is writable for the call.
    if unsafe { GetDiskFreeSpaceExW(path.as_ptr(), &mut available, ptr::null_mut(), ptr::null_mut()) } == 0 {
        // A missing estimate should not disable the existing downloader.
        return Ok(());
    }
    let needed = required(root, pending, stale)?;
    if available < needed {
        return Err(format!("DISK_SPACE:{}:{}", needed.div_ceil(MIB), available / MIB));
    }
    Ok(())
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn counts_partial_download_once_plus_seed_and_previous_files() {
        let root = std::env::temp_dir().join(format!("launcher-space-{}", uuid::Uuid::new_v4()));
        fs::create_dir_all(root.join(".recreated/downloads")).unwrap();
        fs::write(root.join(".recreated/downloads/abc.part"), [0; 5]).unwrap();
        fs::write(root.join("game"), [0; 11]).unwrap();
        fs::write(root.join("old"), [0; 7]).unwrap();
        let entry = |path: &str, mode: &str| Entry {
            path: path.into(), mode: mode.into(), size: 20, sha256: "abc".into(), url: String::new(),
        };
        let pending = [entry("game", "managed"), entry("settings", "seed")];
        let stale = [entry("old", "managed")];
        assert_eq!(required(&root, &pending, &stale).unwrap(), 16 * MIB + 15 + 20 + 11 + 7);
        fs::remove_dir_all(root).unwrap();
    }
}

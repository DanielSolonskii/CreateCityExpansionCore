use base64::{engine::general_purpose::STANDARD, Engine};
use std::{fs, io::Write, path::Path};
use tauri::Manager;

const LIMIT: usize = 6 * 1024 * 1024;
const ERROR: &str = "SAVE_FAILED";

fn png_bytes(data: &str) -> Result<Vec<u8>, &'static str> {
    let encoded = data.strip_prefix("data:image/png;base64,").ok_or(ERROR)?;
    if encoded.len() > LIMIT / 3 * 4 { return Err(ERROR); }
    let bytes = STANDARD.decode(encoded).map_err(|_| ERROR)?;
    if bytes.len() < 45 || bytes.len() > LIMIT
        || !bytes.starts_with(b"\x89PNG\r\n\x1a\n\0\0\0\rIHDR")
        || !bytes.ends_with(b"\0\0\0\0IEND\xaeB\x60\x82") {
        return Err(ERROR);
    }
    for axis in [&bytes[16..20], &bytes[20..24]] {
        if !(1..=8192).contains(&u32::from_be_bytes(axis.try_into().unwrap())) { return Err(ERROR); }
    }
    Ok(bytes)
}

fn save_to(downloads: &Path, png: &str) -> Result<String, &'static str> {
    let bytes = png_bytes(png)?;
    let name = format!("RE-CREATED-Мой-город-{}.png", &uuid::Uuid::new_v4().simple().to_string()[..8]);
    let file = downloads.join(&name);
    let mut output = fs::OpenOptions::new().create_new(true).write(true).open(&file).map_err(|_| ERROR)?;
    if output.write_all(&bytes).and_then(|_| output.flush()).is_err() {
        drop(output);
        let _ = fs::remove_file(file);
        return Err(ERROR);
    }
    Ok(name)
}

#[tauri::command]
pub async fn save_city_souvenir(app: tauri::AppHandle, png: String) -> Result<String, &'static str> {
    let downloads = app.path().download_dir().map_err(|_| ERROR)?;
    tauri::async_runtime::spawn_blocking(move || save_to(&downloads, &png)).await.map_err(|_| ERROR)?
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn city_cards_are_pngs_with_unique_names_in_the_selected_directory() {
        let folder = std::env::temp_dir().join(format!("ccec-test-{}", uuid::Uuid::new_v4()));
        fs::create_dir(&folder).unwrap();
        let png = "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mNk+A8AAQUBAScY42YAAAAASUVORK5CYII=";
        let a = save_to(&folder, png).unwrap();
        let b = save_to(&folder, png).unwrap();
        assert_ne!(a, b);
        for name in [a, b] {
            assert!(name.starts_with("RE-CREATED-") && name.ends_with(".png"));
            assert_eq!(fs::read(folder.join(&name)).unwrap(), png_bytes(png).unwrap());
            fs::remove_file(folder.join(name)).unwrap();
        }
        for invalid in ["data:image/png;base64,eA==", "C:/file.png", "data:image/jpeg;base64,AAAA"] {
            assert!(save_to(&folder, invalid).is_err());
        }
        assert!(png_bytes(&format!("data:image/png;base64,{}", "A".repeat(LIMIT / 3 * 4 + 4))).is_err());
        fs::remove_dir(&folder).unwrap();
    }
}

use crate::update::safe;
use serde::{Deserialize, Serialize};
use std::{fs, path::Path};

#[derive(Clone, Copy, Debug, Deserialize, Serialize, PartialEq, Eq)]
#[serde(rename_all = "lowercase")]
pub enum Mod {
    Iris,
    Horizons,
    Rain,
    Skins,
    Sound,
    WorldEdit,
    Replay,
}

fn identify(path: &str) -> Option<(Mod, &str)> {
    let name = path.strip_prefix("instances/alpha/mods/")?;
    if name.contains(['/', '\\']) || !name.ends_with(".jar") {
        return None;
    }
    let lower = name.to_ascii_lowercase();
    let id = [
        ("iris-neoforge-", Mod::Iris),
        ("irisveil-", Mod::Iris),
        ("distanthorizons-", Mod::Horizons),
        ("particlerain-", Mod::Rain),
        ("skinlayers3d-neoforge-", Mod::Skins),
        ("sound-physics-remastered-neoforge-", Mod::Sound),
        ("worldedit-mod-", Mod::WorldEdit),
        ("reforgedplaymod-", Mod::Replay),
    ]
    .into_iter()
    .find(|(prefix, _)| lower.starts_with(prefix))?
    .1;
    Some((id, name))
}

// Called under the instance lock. The updater verifies every restored JAR before launch.
pub fn restore(root: &Path, path: &str) -> Result<(), String> {
    let Some((_, name)) = identify(path) else {
        return Ok(());
    };
    let parked = safe(root, &format!(".recreated/disabled-mods/{name}"))?;
    if !parked.is_file() {
        return Ok(());
    }
    let active = safe(root, path)?;
    if active.is_file() {
        // An older launcher may already have repaired this managed file.
        return fs::remove_file(parked).map_err(|_| format!("Не удалось очистить кэш {name}"));
    }
    fs::create_dir_all(safe(root, "instances/alpha/mods")?)
        .map_err(|_| "Не удалось восстановить папку модов")?;
    fs::rename(parked, active).map_err(|_| format!("Не удалось вернуть {name} для проверки"))
}

pub fn apply<'a>(
    root: &Path,
    paths: impl Iterator<Item = &'a str>,
    disabled: &[Mod],
) -> Result<(), String> {
    if disabled.is_empty() {
        return Ok(());
    }
    let dir = safe(root, ".recreated/disabled-mods")?;
    fs::create_dir_all(dir).map_err(|_| "Не удалось подготовить папку отключённых модов")?;
    for path in paths {
        let Some((id, name)) = identify(path) else {
            continue;
        };
        if disabled.contains(&id) {
            let source = safe(root, path)?;
            let target = safe(root, &format!(".recreated/disabled-mods/{name}"))?;
            fs::rename(source, target).map_err(|_| {
                format!("Не удалось отключить {name}. Закройте игру и повторите запуск.")
            })?;
        }
    }
    Ok(())
}

#[tauri::command]
pub async fn mod_hardware() -> Result<serde_json::Value, String> {
    tauri::async_runtime::spawn_blocking(|| {
        let mut info = detect().unwrap_or_else(|_| serde_json::json!({"gpus":[]}));
        info["versions"] = installed_versions().unwrap_or_default();
        info
    })
    .await
    .map_err(|_| "Ошибка определения оборудования".to_string())
}

fn installed_versions() -> Option<serde_json::Value> {
    let root = crate::game::root().ok()?;
    let path = safe(&root, "launch.json").ok()?;
    if fs::metadata(&path).ok()?.len() > 4 * 1024 * 1024 {
        return None;
    }
    let manifest: serde_json::Value = serde_json::from_slice(&fs::read(path).ok()?).ok()?;
    let mut versions = serde_json::json!({});
    for entry in manifest["mods"].as_array()? {
        let Some((id, name)) = entry["path"].as_str().and_then(identify) else {
            continue;
        };
        if name.to_ascii_lowercase().starts_with("irisveil-") {
            continue;
        }
        let stem = name.trim_end_matches(".jar");
        let version = match id {
            Mod::Iris => stem.splitn(3, '-').nth(2),
            Mod::Sound | Mod::Replay => stem.rsplit('-').next(),
            _ => stem
                .split('-')
                .find(|s| s.starts_with(|c: char| c.is_ascii_digit())),
        };
        if let Some(v) = version {
            let key = serde_json::to_value(id).ok()?;
            versions[key.as_str()?] = v.split('+').next()?.into();
        }
    }
    Some(versions)
}

fn detect() -> Result<serde_json::Value, String> {
    #[cfg(windows)]
    {
        use std::os::windows::process::CommandExt;
        let script = r#"
        [Console]::OutputEncoding = [Text.Encoding]::UTF8
        $cpu = Get-CimInstance Win32_Processor -OperationTimeoutSec 4 | Select-Object -First 1
        $gpu = @(Get-CimInstance Win32_VideoController -OperationTimeoutSec 4 | Where-Object { $_.ConfigManagerErrorCode -eq 0 } | ForEach-Object { $_.Name })
        @{cpu=$cpu.Name; cores=$cpu.NumberOfCores; gpus=$gpu} | ConvertTo-Json -Compress
        "#;
        let shell = std::env::var_os("SystemRoot").ok_or("Windows недоступна")?;
        let output = std::process::Command::new(
            Path::new(&shell).join("System32/WindowsPowerShell/v1.0/powershell.exe"),
        )
        .args(["-NoProfile", "-NonInteractive", "-Command", script])
        .creation_flags(0x08000000)
        .output()
        .map_err(|_| "Не удалось определить оборудование")?;
        return serde_json::from_slice(&output.stdout)
            .map_err(|_| "Нет данных об оборудовании".into());
    }
    #[cfg(not(windows))]
    Err("Определение оборудования доступно в Windows".into())
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn switch_pair_and_recover_after_interruption() {
        let root = std::env::temp_dir().join(uuid::Uuid::new_v4().to_string());
        fs::create_dir_all(root.join("instances/alpha/mods")).unwrap();
        let paths = [
            "instances/alpha/mods/iris-neoforge-1.jar",
            "instances/alpha/mods/irisveil-1.jar",
            "instances/alpha/mods/BetterF3-1.jar",
            "instances/alpha/mods/sodium-1.jar",
        ];
        for p in paths {
            fs::write(root.join(p), p).unwrap();
        }
        apply(&root, paths.into_iter(), &[Mod::Iris]).unwrap();
        for (i, p) in paths.into_iter().enumerate() {
            assert_eq!(root.join(p).exists(), i >= 2);
            restore(&root, p).unwrap();
            restore(&root, p).unwrap();
            assert_eq!(fs::read_to_string(root.join(p)).unwrap(), p);
        }
        assert!(serde_json::from_str::<Mod>("\"betterf3\"").is_err());
        fs::remove_dir_all(root).unwrap();
    }
}

use serde::Deserialize;
use tauri::{AppHandle, Manager};

#[derive(Deserialize, Clone, Copy)]
#[serde(rename_all = "camelCase")]
pub enum Setting {
    Startup,
    Server,
    Friends,
    Updates,
}

#[derive(Deserialize)]
#[serde(rename_all = "camelCase")]
pub enum Notice {
    Server,
    Friends,
    Launcher,
    Game,
    Ready,
}

#[cfg(windows)]
mod registry {
    use super::Setting;
    use std::{ffi::OsString, io, path::Path};
    use winreg::{enums::HKEY_CURRENT_USER, RegKey};

    const RUN: &str = r"Software\Microsoft\Windows\CurrentVersion\Run";
    const PREFS: &str = r"Software\RECREATED\Launcher";
    const NAME: &str = "RECREATED Launcher";
    const INITIALIZED: &str = "StartupInitialized";

    #[cfg(any(test, all(not(debug_assertions), not(feature = "window-smoke"))))]
    pub fn initialize(root: &RegKey) -> io::Result<()> {
        let (prefs, _) = root.create_subkey(PREFS)?;
        match prefs.get_raw_value(INITIALIZED) {
            Ok(_) => return Ok(()),
            Err(e) if e.kind() == io::ErrorKind::NotFound => {}
            Err(e) => return Err(e),
        }
        let (run, _) = root.create_subkey(RUN)?;
        match run.get_raw_value(NAME) {
            Ok(_) => {}
            Err(e) if e.kind() == io::ErrorKind::NotFound => {
                run.set_value(NAME, &command(&std::env::current_exe()?))?;
            }
            Err(e) => return Err(e),
        }
        prefs.set_value(INITIALIZED, &1u32)
    }

    #[test]
    fn startup_defaults_on_once_and_respects_removal() -> io::Result<()> {
        let user = RegKey::predef(HKEY_CURRENT_USER);
        let path = format!(r"Software\RECREATED-Test-{}", uuid::Uuid::new_v4());
        let (sandbox, _) = user.create_subkey(&path)?;
        initialize(&sandbox)?;
        let (run, _) = sandbox.create_subkey(RUN)?;
        assert_eq!(
            run.get_value::<OsString, _>(NAME)?,
            command(&std::env::current_exe()?)
        );
        run.delete_value(NAME)?;
        initialize(&sandbox)?;
        assert_eq!(
            run.get_raw_value(NAME).unwrap_err().kind(),
            io::ErrorKind::NotFound
        );
        drop(run);
        drop(sandbox);
        user.delete_subkey_all(path)
    }

    fn command(path: &Path) -> OsString {
        let mut value = OsString::from("\"");
        value.push(path);
        value.push("\" --tray");
        value
    }

    fn location(setting: Setting) -> (&'static str, &'static str) {
        match setting {
            Setting::Startup => (RUN, NAME),
            Setting::Server => (PREFS, "NotifyServer"),
            Setting::Friends => (PREFS, "NotifyFriends"),
            Setting::Updates => (PREFS, "NotifyUpdates"),
        }
    }

    pub fn read(setting: Setting) -> io::Result<bool> {
        let (path, name) = location(setting);
        let key = RegKey::predef(HKEY_CURRENT_USER).open_subkey(path);
        let value = key.and_then(|key| match setting {
            Setting::Startup => {
                Ok(key.get_value::<OsString, _>(name)? == command(&std::env::current_exe()?))
            }
            _ => Ok(key.get_value::<u32, _>(name)? != 0),
        });
        match value {
            Err(e) if e.kind() == io::ErrorKind::NotFound => {
                Ok(!matches!(setting, Setting::Startup))
            }
            other => other,
        }
    }

    pub fn write(setting: Setting, enabled: bool) -> io::Result<()> {
        if matches!(setting, Setting::Startup) {
            let (prefs, _) = RegKey::predef(HKEY_CURRENT_USER).create_subkey(PREFS)?;
            prefs.set_value(INITIALIZED, &1u32)?;
        }
        if read(setting)? == enabled {
            return Ok(());
        }
        let (path, name) = location(setting);
        let (key, _) = RegKey::predef(HKEY_CURRENT_USER).create_subkey(path)?;
        match setting {
            Setting::Startup if enabled => key.set_value(name, &command(&std::env::current_exe()?)),
            Setting::Startup => key.delete_value(name),
            _ => key.set_value(name, &u32::from(enabled)),
        }
    }

    #[test]
    fn startup_quotes_the_executable() {
        assert_eq!(
            command(Path::new(r"C:\Мои игры\Launcher.exe")),
            r#""C:\Мои игры\Launcher.exe" --tray"#
        );
    }
}

#[cfg(all(
    windows,
    not(debug_assertions),
    not(test),
    not(feature = "window-smoke")
))]
pub fn initialize_startup() -> std::io::Result<()> {
    registry::initialize(&winreg::RegKey::predef(winreg::enums::HKEY_CURRENT_USER))
}

#[tauri::command]
pub fn desktop_settings() -> Result<serde_json::Value, ()> {
    #[cfg(windows)]
    {
        let get = |setting| registry::read(setting).map_err(|_| ());
        Ok(serde_json::json!({
            "startup": get(Setting::Startup)?,
            "server": get(Setting::Server)?,
            "friends": get(Setting::Friends)?,
            "updates": get(Setting::Updates)?,
        }))
    }
    #[cfg(not(windows))]
    Err(())
}

#[tauri::command]
pub fn set_desktop_setting(setting: Setting, enabled: bool) -> Result<(), ()> {
    #[cfg(windows)]
    {
        registry::write(setting, enabled).map_err(|_| ())
    }
    #[cfg(not(windows))]
    {
        let _ = (setting, enabled);
        Err(())
    }
}

#[tauri::command]
pub fn tray_notice(app: AppHandle, notice: Notice) {
    notify(&app, notice);
}

pub fn notify(app: &AppHandle, notice: Notice) {
    let Some(window) = app.get_webview_window("main") else {
        return;
    };
    if window.is_focused().unwrap_or(false) {
        return;
    }
    let (setting, title, message) = match notice {
        Notice::Server => (Setting::Server, "Сервер снова в сети", "Можно возвращаться в Моржеград."),
        Notice::Friends => (Setting::Friends, "Друг в игре", "Загляните в список друзей в лаунчере."),
        Notice::Launcher => (Setting::Updates, "Обновление лаунчера готово", "Файлы скачаны и проверены."),
        Notice::Game => (Setting::Updates, "Сборка обновлена", "Можно запускать Minecraft."),
        Notice::Ready => (Setting::Updates, "Всё готово к игре", "Запустите Minecraft из лаунчера."),
    };
    #[cfg(windows)]
    if registry::read(setting).unwrap_or(false) {
        crate::windows_notice::show(app, title, message, false);
    }
    #[cfg(not(windows))]
    let _ = (setting, title, message);
}

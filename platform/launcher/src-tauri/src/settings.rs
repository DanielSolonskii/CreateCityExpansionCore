use serde::{Deserialize,Serialize};
use std::fs;
#[derive(Clone,Deserialize,Serialize)]
#[serde(rename_all="camelCase",deny_unknown_fields)]
pub struct Settings {
    #[serde(default="default_disabled_mods")]
    pub disabled_mods: Vec<crate::optional_mods::Mod>,
    pub memory_gb: u64,
    pub width: u16,
    pub height: u16,
    pub hide_after_launch: bool,
    #[serde(default="yes")]
    pub auto_start: bool,
    #[serde(default="yes")]
    pub diagnostics_enabled: bool,
    #[serde(default)]
    pub dynamic_resources: bool,
}
fn default_disabled_mods() -> Vec<crate::optional_mods::Mod> {
    use crate::optional_mods::Mod;
    vec![Mod::Iris, Mod::Horizons, Mod::Replay]
}
fn yes()->bool{true}
impl Default for Settings {fn default()->Self{Self{disabled_mods:default_disabled_mods(),memory_gb:4,width:1280,height:720,hide_after_launch:false,auto_start:true,diagnostics_enabled:true,dynamic_resources:false}}}

#[test]
fn dynamic_resources_requires_opt_in() {
    let mut legacy = serde_json::to_value(Settings::default()).unwrap();
    assert_eq!(legacy.as_object_mut().unwrap().remove("dynamicResources"), Some(false.into()));
    let mut settings: Settings = serde_json::from_value(legacy).unwrap();
    assert!(!settings.dynamic_resources);
    settings.dynamic_resources = true;
    let saved = serde_json::to_vec(&settings).unwrap();
    assert!(serde_json::from_slice::<Settings>(&saved).unwrap().dynamic_resources);
}
impl Settings { fn validate(&self)->Result<(),String>{if self.memory_gb < 4 || ![(1280,720),(1600,900),(1920,1080)].contains(&(self.width,self.height)){return Err("Недопустимые параметры игры".into());}Ok(())} }
pub fn load()->Result<Settings,String>{
    match fs::read(crate::game::root()?.join("launcher-settings.json")){Ok(bytes)=>{let value:Settings=serde_json::from_slice(&bytes).map_err(|_|"Не удалось прочитать настройки")?;value.validate()?;Ok(value)},Err(e) if e.kind()==std::io::ErrorKind::NotFound=>Ok(Settings::default()),Err(_)=>Err("Не удалось открыть настройки".into())}
}
#[derive(Serialize)]
#[serde(rename_all="camelCase")]
pub struct MemoryInfo { pub(crate) total_gb:u64, pub max_gb:u64, recommended_gb:u64 }
fn memory_budget(total_gb:u64)->MemoryInfo {
    let reserve=if total_gb>=12 {4}else{2};
    let preferred=total_gb.saturating_sub(reserve);
    MemoryInfo {total_gb,max_gb:total_gb,recommended_gb:if preferred>=8 {6}else{4.min(total_gb)}}
}
#[tauri::command]
pub fn launcher_memory()->Result<MemoryInfo,String>{
    #[cfg(windows)] unsafe {
        use windows_sys::Win32::System::SystemInformation::{GetPhysicallyInstalledSystemMemory,GlobalMemoryStatusEx,MEMORYSTATUSEX};
        let mut installed_kib = 0;
        if GetPhysicallyInstalledSystemMemory(&mut installed_kib) != 0 && installed_kib > 0 {
            return Ok(memory_budget(installed_kib.div_ceil(1024 * 1024)));
        }
        let mut status:MEMORYSTATUSEX=std::mem::zeroed();status.dwLength=std::mem::size_of::<MEMORYSTATUSEX>() as u32;
        if GlobalMemoryStatusEx(&mut status)==0{return Err("Не удалось определить RAM компьютера".into());}
        Ok(memory_budget(status.ullTotalPhys.div_ceil(1024*1024*1024)))
    }
    #[cfg(not(windows))] {Err("Определение RAM доступно в Windows Launcher".into())}
}
pub fn validate_memory(memory_gb:u64)->Result<(),String>{
    validate_budget(memory_gb, launcher_memory()?.max_gb)
}
fn validate_budget(memory_gb: u64, max_gb: u64) -> Result<(), String> {
    if max_gb < 4 {
        return Err("Недостаточно памяти. Игре нужно не менее 4 ГБ.".into());
    }
    if !(4..=max_gb).contains(&memory_gb) {
        let range = if max_gb == 4 { "4".into() } else { format!("4–{max_gb}") };
        return Err(format!("Недостаточно памяти. Выберите {range} ГБ в настройках игры."));
    }
    Ok(())
}
#[tauri::command]pub fn launcher_settings()->Result<Settings,String>{load()}
#[tauri::command]pub fn save_launcher_settings(settings:Settings)->Result<(),String>{
    settings.validate()?;validate_memory(settings.memory_gb)?;let root=crate::game::root()?;fs::create_dir_all(&root).map_err(|_|"Не удалось создать папку настроек")?;let temp=root.join(format!("launcher-settings-{}.tmp",uuid::Uuid::new_v4()));
    fs::write(&temp,serde_json::to_vec(&settings).map_err(|_|"Некорректные настройки")?).map_err(|_|"Не удалось сохранить настройки")?;fs::rename(temp,root.join("launcher-settings.json")).map_err(|_|"Не удалось применить настройки".to_string())
}
fn game_folder(root: &std::path::Path) -> std::path::PathBuf {
    // Explorer expects native separators even when the filesystem accepts '/'.
    root.join("instances").join("alpha")
}

#[tauri::command]
pub fn game_folder_path() -> Result<std::path::PathBuf, String> {
    Ok(game_folder(&crate::game::root()?))
}

#[tauri::command]
pub fn open_game_folder() -> Result<(), String> {
    let dir = game_folder(&crate::game::root()?);
    fs::create_dir_all(&dir).map_err(|_| "Не удалось открыть папку игры")?;
    std::process::Command::new("explorer.exe")
        .arg(dir)
        .spawn()
        .map_err(|_| "Не удалось открыть проводник")?;
    Ok(())
}

#[cfg(all(test, windows))]
#[test]
fn explorer_receives_native_game_folder_path() {
    let root = std::path::Path::new(r"C:\Users\Имя игрока\AppData\Local\Recreated");
    assert_eq!(
        game_folder(root).as_os_str(),
        r"C:\Users\Имя игрока\AppData\Local\Recreated\instances\alpha"
    );
}

#[cfg(test)]mod tests {use super::*;#[test]fn validates_settings(){let s=Settings::default();assert!(s.validate().is_ok());let s:Settings=serde_json::from_slice(&serde_json::to_vec(&s).unwrap()).unwrap();assert_eq!(s.memory_gb,4);for memory_gb in [0,3]{assert!(Settings{memory_gb,..Settings::default()}.validate().is_err());}assert!(Settings{width:1,..Settings::default()}.validate().is_err());}}

#[cfg(test)]mod compatibility {use super::*;#[test]fn old_settings_enable_auto_start(){let s:Settings=serde_json::from_str(r#"{"memoryGb":4,"width":1280,"height":720,"hideAfterLaunch":false}"#).unwrap();assert!(s.auto_start);}}

#[cfg(test)]mod memory_tests{use super::*;
    #[test]
    fn low_memory_does_not_suggest_an_impossible_range() {
        assert!(validate_budget(4, 2).unwrap_err().contains("не менее 4 ГБ"));
        assert!(validate_budget(6, 4).unwrap_err().contains("Выберите 4 ГБ"));
        assert!(validate_budget(7, 6).unwrap_err().contains("4–6 ГБ"));
        assert!(validate_budget(4, 4).is_ok());
        assert!(validate_budget(6, 6).is_ok());
    }
    #[test]fn reserves_memory_for_windows_and_caps_heap(){
        for (total, recommended) in [(4,4),(8,4),(16,6),(32,6),(256,6)] {
            let info = memory_budget(total);
            assert_eq!(info.max_gb, total);
            assert_eq!(info.recommended_gb, recommended);
            assert!(validate_budget(total, info.max_gb).is_ok());
            assert!(validate_budget(total + 1, info.max_gb).is_err());
            assert!(Settings { memory_gb: total, ..Settings::default() }.validate().is_ok());
        }
    }
    #[test]#[cfg(windows)]fn reads_real_windows_memory(){assert!(launcher_memory().unwrap().total_gb>0);}
}

#[cfg(test)]
mod mod_defaults {
    use super::*;
    #[test]
    fn missing_selection_and_explicit_all_enabled_are_distinct() {
        let legacy: Settings = serde_json::from_str(r#"{"memoryGb":4,"width":1280,"height":720,"hideAfterLaunch":false}"#).unwrap();
        assert_eq!(legacy.disabled_mods, Settings::default().disabled_mods);
        assert_eq!(serde_json::to_value(&legacy).unwrap()["disabledMods"], serde_json::json!(["iris","horizons","replay"]));
        let chosen = Settings { disabled_mods: vec![], ..legacy };
        let restored: Settings = serde_json::from_slice(&serde_json::to_vec(&chosen).unwrap()).unwrap();
        assert!(restored.disabled_mods.is_empty());
    }
}

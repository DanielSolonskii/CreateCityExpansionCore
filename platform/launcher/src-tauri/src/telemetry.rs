//! Owner-bound, typed diagnostics. No secrets, logs, coordinates or chat in disk events.
use serde::{Serialize,Deserialize};
use serde_json::{json,Value};
use std::{collections::HashSet,fs,path::PathBuf,sync::{Arc,Mutex,OnceLock,atomic::{AtomicBool,AtomicU64,Ordering}},time::{Instant,SystemTime,UNIX_EPOCH,Duration}};
static IO:Mutex<()>=Mutex::new(());
static STARTED:AtomicBool=AtomicBool::new(false);
static SURVEY:Mutex<Option<Attempt>>=Mutex::new(None);
static START_TIME:OnceLock<Instant>=OnceLock::new();
static OPEN_MS:AtomicU64=AtomicU64::new(0);
const MAX_MS:u64=604800000;
#[derive(Clone)]pub struct Attempt{pub id:String,device:String,start:Instant,failure:Arc<Mutex<&'static str>>}
#[derive(Serialize,Deserialize)]#[serde(rename_all="camelCase")]
struct Event{id:String,attempt_id:String,r#type:String,code:String,value:i64,elapsed_ms:u64,occurred_at_ms:u64,version:String}
#[derive(Serialize,Deserialize)]#[serde(rename_all="camelCase")]
struct Envelope{device_id:String,event:Event}
fn now()->u64{SystemTime::now().duration_since(UNIX_EPOCH).unwrap_or_default().as_millis() as u64}
fn directory()->Option<PathBuf>{Some(crate::game::root().ok()?.join(".telemetry-outbox"))}
impl Attempt{
 pub fn begin(enabled:bool)->Option<Self>{
  if !enabled{return None;}let base=crate::account::base_url(option_env!("VITE_ACCOUNT_API_BASE_URL").unwrap_or("")).ok()?;
  let device=crate::credential_store::read(&crate::credential_store::target(base.as_str())).ok()??;
  if device.revoke_pending||device.endpoint!=base.as_str(){return None;}
  let a=Self{id:uuid::Uuid::new_v4().to_string(),device:device.device_id,start:Instant::now(),failure:Arc::new(Mutex::new("FAILED"))};
  a.event("LAUNCH_CLICK","OK",0);
  let elapsed=OPEN_MS.swap(0,Ordering::Relaxed);
  if elapsed>0 {a.event("LAUNCH_STAGE","OPEN",elapsed as i64);}
  Some(a)
 }
 pub fn event(&self,kind:&str,code:&str,value:i64){
  self.record(kind,code,value,env!("CARGO_PKG_VERSION"));
 }
 fn record(&self,kind:&str,code:&str,value:i64,version:&str){
  let Some(dir)=directory()else{return;};let Ok(_guard)=IO.lock()else{return;};
  if fs::create_dir_all(&dir).is_err(){return;}
  if fs::read_dir(&dir).map(|d|d.count()).unwrap_or(256)>=256{return;}
  let id=uuid::Uuid::new_v4().to_string();let event=Event{id:id.clone(),attempt_id:self.id.clone(),r#type:kind.into(),code:code.into(),value,elapsed_ms:self.elapsed(),occurred_at_ms:now(),version:version.into()};
  let payload=Envelope{device_id:self.device.clone(),event};if let Ok(bytes)=serde_json::to_vec(&payload){let tmp=dir.join(format!("{id}.tmp"));if fs::write(&tmp,bytes).is_ok(){let _=fs::rename(tmp,dir.join(format!("{:020}-{id}.json",now())));}}
 }
 fn elapsed(&self) -> u64 { self.start.elapsed().as_millis().min(MAX_MS as u128) as u64 }
 pub fn stage(&self, code: &'static str) {
    self.event("LAUNCH_STAGE", code, self.elapsed() as i64);
 }
 pub fn entering(&self, section: &'static str) {
    if let Ok(mut stage) = self.failure.lock() { *stage = section; }
 }
 pub fn failed(&self) {
    let stage = self.failure.lock().map(|s| *s).unwrap_or("FAILED");
    self.event("LAUNCH_FAILED", stage, 0);
 }
 pub fn build(&self, version: &str) {
    if valid_build(version) { self.record("GAME_BUILD", "OK", 0, version); }
 }
 pub fn configuration(&self, options: &crate::settings::Settings) {
    if !options.diagnostics_enabled { return; }
    #[cfg(windows)]
    {
        if let Some(version) = windows_release() {
            self.event("LAUNCH_CONFIG", "WINDOWS_MAJOR", version);
        }
        if let Some(vendor) = windows_processor() {
            self.event("LAUNCH_CONFIG", vendor, 1);
        }
    }
    if let Ok(info) = crate::settings::launcher_memory() {
        self.event("LAUNCH_CONFIG", "RAM_GB", info.total_gb.min(4096) as i64);
    }
    if let Ok(threads) = std::thread::available_parallelism() {
        self.event("LAUNCH_CONFIG", "CPU_THREADS", threads.get().min(4096) as i64);
    }
    for (code, value) in [
        ("HEAP_GB", options.memory_gb as i64), ("HEIGHT", options.height as i64),
        ("AUTO_START", options.auto_start as i64), ("FAST_START", options.dynamic_resources as i64),
        ("DISABLED_MODS", disabled_mask(&options.disabled_mods)),
    ] { self.event("LAUNCH_CONFIG", code, value); }
 }
 pub fn ended(&self,code:Option<i32>,running:Duration){
    self.event("PROCESS_EXIT",if code==Some(0){"OK"}else if code.is_some(){"ABNORMAL"}else{"UNKNOWN"},code.unwrap_or(0) as i64);
    if running>=Duration::from_secs(600){*SURVEY.lock().unwrap()=Some(self.clone());}
 }
}

// Both Windows desktop releases use NT 10. Only the broad release and a
// fixed processor vendor code can leave these helpers, never registry text.
#[cfg(windows)]
fn windows_release() -> Option<i64> {
    use winreg::{enums::{HKEY_LOCAL_MACHINE, KEY_READ, KEY_WOW64_64KEY}, RegKey};
    let key = RegKey::predef(HKEY_LOCAL_MACHINE).open_subkey_with_flags(
        r"SOFTWARE\Microsoft\Windows NT\CurrentVersion", KEY_READ | KEY_WOW64_64KEY).ok()?;
    let installation: String = key.get_value("InstallationType").ok()?;
    let major: u32 = key.get_value("CurrentMajorVersionNumber").ok()?;
    let build: String = key.get_value("CurrentBuildNumber").ok()?;
    desktop_release(&installation, major, build.parse().ok()?)
}

#[cfg(any(windows, test))]
fn desktop_release(installation: &str, major: u32, build: u32) -> Option<i64> {
    match (installation, major, build) {
        ("Client", 10, 10240..=19045) => Some(10),
        ("Client", 10, 22000..) => Some(11),
        _ => None,
    }
}

#[cfg(windows)]
fn windows_processor() -> Option<&'static str> {
    use winreg::{enums::HKEY_LOCAL_MACHINE, RegKey};
    let key = RegKey::predef(HKEY_LOCAL_MACHINE)
        .open_subkey(r"HARDWARE\DESCRIPTION\System\CentralProcessor\0").ok()?;
    let vendor: String = key.get_value("VendorIdentifier").ok()?;
    processor_code(&vendor)
}

#[cfg(any(windows, test))]
fn processor_code(vendor: &str) -> Option<&'static str> {
    match vendor {
        "GenuineIntel" => Some("CPU_INTEL"),
        "AuthenticAMD" => Some("CPU_AMD"),
        _ => None,
    }
}

fn disabled_mask(disabled: &[crate::optional_mods::Mod]) -> i64 {
    use crate::optional_mods::Mod::*;
    [Iris, Horizons, Rain, Skins, Sound, WorldEdit, Replay].iter().enumerate()
        .filter(|(_,item)| disabled.contains(item)).fold(0, |mask, (i,_)| mask | (1 << i))
}

fn valid_build(version: &str) -> bool {
    version.len() <= 40 && version.strip_prefix("alpha-").is_some_and(|v| !v.is_empty() &&
        v.bytes().all(|b| b.is_ascii_alphanumeric() || matches!(b, b'.' | b'-' | b'_')))
}

// Only fixed codes and bounded numeric values cross the launcher IPC boundary. The log
// prefix and any other stdout content are never retained in an event or transmitted.
#[derive(Default)]
pub struct ClientSignals(HashSet<&'static str>);
impl ClientSignals {
    fn parse(&mut self, line: &str) -> Option<(&'static str, i64)> {
        // Minecraft 1.21.1 prints this only after saving a report. Do not retain
        // the trailing local path or treat a failed write / chat as a report.
        let line = line.trim_end();
        if let Some((prefix, path)) = line.split_once("#@!@# Game crashed! Crash report saved to: #@!@# ") {
            if !path.is_empty() && (prefix.is_empty() || prefix.ends_with("[STDOUT]: ")) {
                return self.0.insert("CRASH_REPORT").then_some(("CRASH_REPORT", 0));
            }
            return None;
        }
        let (prefix, marker) = line.split_once("RECREATED_DIAG_V1 ")?;
        if prefix.contains("[CHAT]") { return None; }
        let (key, value) = match marker {
            "NEOFORGE" => ("NEOFORGE", 0), "MODS_READY" => ("MODS_READY", 0),
            "RESOURCES" => ("RESOURCES", 0), "MAIN_MENU" => ("MAIN_MENU", 0),
            "CONNECT" => ("CONNECT", 0), "WORLD_READY" => ("WORLD_READY", 0),
            "GPU_NVIDIA" => ("GPU_NVIDIA", 1), "GPU_AMD" => ("GPU_AMD", 1),
            "GPU_INTEL" => ("GPU_INTEL", 1), "GPU_OTHER" => ("GPU_OTHER", 1),
            "SHADERS:0" => ("SHADERS", 0), "SHADERS:1" => ("SHADERS", 1),
            _ => {
                let (name, number) = marker.split_once(':')?;
                let value = number.parse::<u8>().ok()?;
                match (name, value) {
                    ("RENDER_DISTANCE", 2..=128) => ("RENDER_DISTANCE", value as i64),
                    ("GPU_FAMILY", 1..=6) => ("GPU_FAMILY", value as i64),
                    ("VRAM_GB", 2 | 4 | 6 | 8 | 12 | 16 | 24 | 32) => ("VRAM_GB", value as i64),
                    _ => return None,
                }
            }
        };
        let slot = match key {
            "GPU_NVIDIA" | "GPU_INTEL" | "GPU_AMD" | "GPU_OTHER" => "GPU",
            _ => key,
        };
        self.0.insert(slot).then_some((key, value))
    }
    pub fn capture(&mut self, line: &str, attempt: &Attempt) {
        if let Some((code, value)) = self.parse(line) {
            if code.starts_with("GPU_") || matches!(code, "VRAM_GB" | "SHADERS" | "RENDER_DISTANCE") {
                attempt.event("LAUNCH_CONFIG", code, value);
            } else { attempt.stage(code); }
        }
    }
}

pub fn window_ready() {
    if let Some(start) = START_TIME.get() {
        OPEN_MS.store(start.elapsed().as_millis().min(MAX_MS as u128) as u64, Ordering::Relaxed);
    }
}
pub fn start(){if STARTED.swap(true,Ordering::SeqCst){return;}START_TIME.get_or_init(Instant::now);std::thread::spawn(||loop{let _=tauri::async_runtime::block_on(flush());std::thread::sleep(Duration::from_secs(5));});}
async fn flush()->Option<()>{
 if !crate::settings::load().ok()?.diagnostics_enabled{return None;}
 let base=crate::account::base_url(option_env!("VITE_ACCOUNT_API_BASE_URL").unwrap_or("")).ok()?;
 let credential=crate::credential_store::read(&crate::credential_store::target(base.as_str())).ok()??;
 if credential.revoke_pending||credential.endpoint!=base.as_str(){return None;}
 let dir=directory()?;let mut files=fs::read_dir(dir).ok()?.filter_map(Result::ok).map(|e|e.path()).filter(|p|p.extension().is_some_and(|e|e=="json")).collect::<Vec<_>>();files.sort();
 let mut selected=Vec::new();let mut events=Vec::new();
 for path in files.into_iter().take(256){
  if fs::symlink_metadata(&path).ok()?.file_type().is_symlink(){continue;}
  if fs::metadata(&path).ok()?.len()>4096{let _=fs::remove_file(path);continue;}
  let Ok(data)=fs::read(&path)else{continue;};let Ok(envelope)=serde_json::from_slice::<Envelope>(&data)else{let _=fs::remove_file(path);continue;};
  if now().saturating_sub(envelope.event.occurred_at_ms)>604800000{let _=fs::remove_file(path);continue;}
  if envelope.device_id!=credential.device_id{continue;}
  selected.push(path);events.push(envelope.event);if events.len()>=32{break;}
 }
 if events.is_empty(){return Some(());}
 let reply=crate::device::wire(&base,&format!("/api/auth/devices/{}/telemetry",credential.device_id),"POST",Some(&credential.secret),Some(json!({"events":events}))).await.ok()?;
 if reply.status==200||matches!(reply.status,400|401|403|409){for file in selected{let _=fs::remove_file(file);}}
 Some(())
}
fn current_ticket()->Option<Attempt>{
 if !crate::settings::load().ok()?.diagnostics_enabled{return None;}
 let a=SURVEY.lock().ok()?.clone()?;let base=crate::account::base_url(option_env!("VITE_ACCOUNT_API_BASE_URL").unwrap_or("")).ok()?;
 let device=crate::credential_store::read(&crate::credential_store::target(base.as_str())).ok()??;
 if device.device_id!=a.device||device.revoke_pending{return None;}
 let root=crate::game::root().ok()?;let last=fs::read_to_string(root.join("telemetry-survey-at")).ok().and_then(|s|s.parse::<u64>().ok()).unwrap_or(0);
 if now().saturating_sub(last)<604800000{return None;}Some(a)
}
#[tauri::command]pub fn telemetry_survey()->Value{json!({"available":current_ticket().is_some()})}
#[tauri::command]pub fn telemetry_feedback(reason:String,interest:String,activity:Option<String>)->Result<(),String>{
 let activity=activity.as_deref().unwrap_or("SKIP");
 if !valid_feedback(&reason,&interest,activity){return Err("Некорректный ответ".into());}
 let Some(a)=current_ticket()else{return Ok(());};*SURVEY.lock().unwrap()=None;
 if activity!="SKIP"{a.event("SURVEY_ACTIVITY",activity,0);}
 if reason!="SKIP"{a.event("SURVEY_REASON",&reason,0);}if interest!="SKIP"{a.event("SURVEY_INTEREST",&interest,0);}
 if let Ok(root)=crate::game::root(){let _=fs::write(root.join("telemetry-survey-at"),now().to_string());}Ok(())
}
fn valid_feedback(reason:&str,interest:&str,activity:&str) -> bool {
    const THEMES: &[&str] = &["SKIP","BUILD","CITY","INDUSTRY","TRADE","RAIL","SOCIAL","EXPLORE","OTHER"];
    ["SKIP","GOOD","LAGS","CONFUSING","NO_GOAL","OTHER","CRASH","NETWORK","PERFORMANCE","CONTROLS","CONTENT"].contains(&reason)
        && (THEMES.contains(&interest) || matches!(interest,"EVENTS"|"QUESTS")) && THEMES.contains(&activity)
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn hardware_markers_are_coarse_and_independent() {
        assert_eq!(desktop_release("Client", 10, 19045), Some(10));
        assert_eq!(desktop_release("Client", 10, 22000), Some(11));
        assert_eq!(desktop_release("Client", 10, 26100), Some(11));
        assert_eq!(desktop_release("Server", 10, 26100), None);
        assert_eq!(desktop_release("Client", 6, 9600), None);
        assert_eq!(processor_code("AuthenticAMD"), Some("CPU_AMD"));
        assert_eq!(processor_code("GenuineIntel"), Some("CPU_INTEL"));
        assert_eq!(processor_code("GenuineIntel model"), None);
        let mut signals = ClientSignals::default();
        for invalid in ["GPU_FAMILY:0","GPU_FAMILY:7","GPU_FAMILY:RTX","VRAM_GB:11",
                        "VRAM_GB:65","VRAM_GB:8 private","WINDOWS_MAJOR:11","CPU_INTEL:1"] {
            assert!(signals.parse(&format!("RECREATED_DIAG_V1 {invalid}")).is_none());
        }
        assert_eq!(signals.parse("RECREATED_DIAG_V1 GPU_NVIDIA"), Some(("GPU_NVIDIA", 1)));
        assert_eq!(signals.parse("RECREATED_DIAG_V1 GPU_FAMILY:1"), Some(("GPU_FAMILY", 1)));
        assert!(signals.parse("RECREATED_DIAG_V1 GPU_FAMILY:2").is_none());
        assert_eq!(signals.parse("RECREATED_DIAG_V1 VRAM_GB:12"), Some(("VRAM_GB", 12)));
        assert!(signals.parse("RECREATED_DIAG_V1 VRAM_GB:16").is_none());
    }
    #[test]
    fn accepts_fixed_markers_once_and_never_uses_log_content() {
        let mut signals=ClientSignals::default();
        assert_eq!(signals.parse("[STDOUT]: RECREATED_DIAG_V1 WORLD_READY\r\n"),Some(("WORLD_READY",0)));
        assert!(signals.parse("RECREATED_DIAG_V1 WORLD_READY").is_none());
        assert!(signals.parse("RECREATED_DIAG_V1 MODS_READY secret").is_none());
        assert!(signals.parse("RECREATED_DIAG_V1 RENDER_DISTANCE:255").is_none());
        assert_eq!(signals.parse("RECREATED_DIAG_V1 RENDER_DISTANCE:14"),Some(("RENDER_DISTANCE",14)));
        assert_eq!(signals.parse("RECREATED_DIAG_V1 GPU_AMD"),Some(("GPU_AMD",1)));
        assert!(signals.parse("RECREATED_DIAG_V1 GPU_NVIDIA").is_none());
        assert!(signals.parse("RECREATED_DIAG_V1 SHADERS:filename.zip").is_none());
        assert!(signals.parse("[CHAT] RECREATED_DIAG_V1 MAIN_MENU").is_none());
        assert!(signals.parse("#@?@# Game crashed! Crash report could not be saved. #@?@#").is_none());
        assert!(signals.parse("[CHAT] #@!@# Game crashed! Crash report saved to: #@!@# nope").is_none());
        let crash = "[STDOUT]: #@!@# Game crashed! Crash report saved to: #@!@# /private/report.txt";
        assert_eq!(signals.parse(crash),Some(("CRASH_REPORT",0)));
        assert!(signals.parse(crash).is_none());
    }
    #[test]
    fn configuration_and_feedback_are_bounded() {
        assert_eq!(disabled_mask(&crate::settings::Settings::default().disabled_mods),67);
        assert!(valid_build("alpha-0.1.23"));
        assert!(!valid_build("alpha-http://site?token"));
        assert!(!valid_build(&"alpha-".repeat(10)));
        assert!(valid_feedback("SKIP","SKIP","SKIP"));
        assert!(valid_feedback("CRASH","QUESTS","EXPLORE"));
        assert!(!valid_feedback("my message","QUESTS","CITY"));
        assert!(!valid_feedback("NETWORK","/path","BUILD"));
        assert!(!valid_feedback("GOOD","TRADE","PRIVATE"));
    }
}

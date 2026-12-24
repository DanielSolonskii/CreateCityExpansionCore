import { invoke } from "@tauri-apps/api/core";
export type ModId = "iris" | "horizons" | "rain" | "skins" | "sound" | "worldedit" | "replay";
export interface LauncherSettings {disabledMods?:ModId[];memoryGb:number;width:number;height:number;hideAfterLaunch:boolean;autoStart?:boolean;diagnosticsEnabled?:boolean;dynamicResources?:boolean}
export const defaultSettings:LauncherSettings={disabledMods:["iris","horizons","replay"],memoryGb:4,width:1280,height:720,hideAfterLaunch:false,autoStart:true,diagnosticsEnabled:true};
export interface MemoryInfo { totalGb:number;maxGb:number;recommendedGb:number }
export const launcherSettings = {
  load: () => invoke<LauncherSettings>("launcher_settings"),
  memory: () => invoke<MemoryInfo>("launcher_memory"),
  save: (settings: LauncherSettings) => invoke<void>("save_launcher_settings", { settings }),
  folderPath: () => invoke<string>("game_folder_path"),
  openFolder: () => invoke<void>("open_game_folder"),
};

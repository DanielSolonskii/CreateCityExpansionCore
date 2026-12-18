// Windows, prepared client. Uses a disposable game directory and no account or Quick Play.
import { copyFileSync, mkdirSync, mkdtempSync, readFileSync, readdirSync, rmSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { spawn } from "node:child_process";
import { setTimeout as sleep } from "node:timers/promises";

const root = join(process.env.LOCALAPPDATA, "Recreated");
const source = join(root, "instances", "alpha");
const manifest = JSON.parse(readFileSync(join(root, "launch.json"), "utf8"));
const libs = manifest.libraries.map(lib => join(root, lib.path));
const mode = process.argv[2] ?? "baseline";
if (!["baseline", "dynamic"].includes(mode)) throw Error("Expected baseline or dynamic");
const dir = mkdtempSync(join(tmpdir(), "recreated-bench-"));
let child;
try {
  for (const name of ["config", "mods", "natives"]) mkdirSync(join(dir, name));
  for (const file of readdirSync(join(source, "mods")).filter(f => f.endsWith(".jar")))
    copyFileSync(join(source, "mods", file), join(dir, "mods", file));
  writeFileSync(join(dir, "classpath.txt"), libs.join("\n"));
  const vars = {
    classpath: libs.join(";"), classpath_separator: ";", library_directory: join(root, "libraries"),
    natives_directory: join(dir, "natives"), assets_root: join(root, "assets"), assets_index_name: "17",
    launcher_name: "Recreated", launcher_version: "benchmark", version_name: "neoforge-21.1.251",
    game_directory: ".", auth_player_name: "Benchmark", auth_uuid: "00000000000000000000000000000001",
    auth_access_token: "0", clientid: "0", auth_xuid: "0", user_type: "legacy", version_type: "release"
  };
  const args = ["-Xms1G", "-Xmx4G", "-Dccec.telemetry.disabled=true", "-DlegacyClassPath.file=classpath.txt",
    ...(mode === "dynamic" ? ["-Dmodernfix.config.mixin.perf.dynamic_resources=true"] : []),
    ...manifest.jvm, manifest.logging, manifest.mainClass, "--width", "854", "--height", "480"];
  for (let i = 0; i < manifest.game.length; i += 2) {
    const key = manifest.game[i];
    if (/^--(username|version|gameDir|assetsDir|assetIndex|uuid|accessToken|clientId|xuid|userType|versionType|fml\..+|launchTarget)$/.test(key))
      args.push(key, manifest.game[i + 1]);
  }
  writeFileSync(join(dir, "bench.args"), args.map(arg => JSON.stringify(arg.replace(/\$\{(\w+)\}/g,
    (_, key) => { if (!Object.hasOwn(vars, key)) throw Error(key); return vars[key]; }))).join("\n"));
  const start = performance.now();
  child = spawn(join(root, "runtime", "java-21", "bin", "java.exe"), ["@bench.args"],
    { cwd: dir, windowsHide: true, stdio: ["ignore", "pipe", "pipe"] });
  let tail = "";
  const collect = data => { tail = (tail + data).slice(-2000); };
  child.stdout.on("data", collect);
  child.stderr.on("data", collect);
  const stages = {};
  while (true) {
    await sleep(200);
    const elapsed = Math.round(performance.now() - start);
    if (elapsed > 150000 || child.exitCode !== null) throw Error(tail);
    let log;
    try { log = readFileSync(join(dir, "logs", "latest.log"), "utf8"); }
    catch (error) { if (error.code === "ENOENT") continue; throw error; }
    for (const [stage, marker] of Object.entries({ reload: "Reloading ResourceManager:",
      blocks: "minecraft:textures/atlas/blocks.png-atlas", shaders: "Finished uploading vanilla shaders" })) {
      if (!stages[stage] && log.includes(marker)) {
        stages[stage] = elapsed;
        console.log(mode, stage, elapsed, "ms");
      }
    }
    const startup = log.match(/Game took ([\d.]+) seconds to start/);
    if (startup && !stages.started) {
      stages.started = elapsed;
      console.log(mode, "ModernFix", startup[1], "seconds");
    }
    if (stages.started && stages.shaders && elapsed > stages.started + 4000) {
      for (const line of log.split("\n").filter(s => s.includes("/ERROR]")).slice(0, 8))
        console.log(line.slice(0, 340));
      console.log(mode, "error lines", (log.match(/\/ERROR\]/g) ?? []).length);
      break;
    }
  }
} finally {
  if (child?.pid && child.exitCode === null && child.signalCode === null) {
    const exited = new Promise(resolve => child.once("exit", resolve));
    child.kill();
    await exited;
  }
  rmSync(dir, { recursive: true, force: true, maxRetries: 5 });
}

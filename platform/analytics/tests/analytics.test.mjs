import test from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { JSDOM } from "jsdom";

const read = path => readFileSync(new URL("../public/" + path, import.meta.url), "utf8");
const doc = read("index.html");
const source = read("analytics.js");
const day = "2026-11-18";
const next = "2026-11-20";
const html = "<img src=x onerror=alert(1)>";
const response = body => ({ ok: true, status: 200, json: async () => body });
const wait = () => new Promise(resolve => setImmediate(resolve));
function report(days = 30) {
  return {
    days, generatedAt: next + "T16:00:00Z", from: days ? day + "T00:00:00Z" : null,
    online: 0, sync: { lastSuccess: day + "T00:00:00Z", status: "ok", rows: 109 },
    metrics: { dau: 22, wau: 43, mau: 55, sessions: 100, onlineSeconds: 10000, activeSeconds: 4500, afkSeconds: 1000,
      passiveSeconds: 3000, unknownSeconds: 1500, coveredSeconds: 10000, attempts: 15 },
    alerts: [{ level: "warning", message: html }],
    tables: {
      daily: [{ day, players: 2, sessions: 1 }, { day: next, players: 6, sessions: 7 }],
      interests: [{ category: "engineering", seconds: 135 }], actions: [{ action: "BUILD", count: 15, players: 5 }],
      hours: [{ weekday: 1, hour: 5, players: 11, activeSeconds: 7200 }],
      retention: [{ cohort: "all", day: 1, percent: 0, eligible: 4, returned: 0 },
        { cohort: "all", day: 30, percent: null, eligible: 0, returned: 0 }],
      funnel: [{ step: "LAUNCH_CLICK", count: 15 }], milestones: [{ step:"FIRST_DEATH", players:3, medianSeconds:25 }],
      cities: Array.from({ length: 41 }, (_, i) => ({ city: i ? "Город " + i : html, players: i, projects:null, activeSeconds:i })),
      lifecycle: [{day, sessionsPerPlayer: 1.5, medianGapSeconds: 60, medianFirstSessionSeconds: 180}],
      exitActivity: [{ category:"engineering", players:2, seconds:120 }],
      economy: [{ day, trades: 1, turnover: 20, priceIndex:100, basketSize:2 }], wealth: [{day,wallets:100,cityCount:3}],
      prices: [{ day,item:"minecraft:iron_ingot",medianPrice:5,quantity:4 },
        { day,item:"minecraft:gold_ingot",medianPrice:17,quantity:8 }],
      goods: [{ item: "minecraft:iron_ingot", quantity: 5 }], mods: [{ mod: "create", players: 7 }],
      content: [{ item:"create:wheel", players: 3 }], outcomes: [{type:"UI_ACTION",code:"OK",count:9}],
      regions: [{dimension:"minecraft:overworld",x:-1,z:2,players:12,seconds:84,placed:9,deaths:0,topic:"engineering"},
        {dimension:"minecraft:overworld",x:-2,z:5,players:7,seconds:240,placed:0,deaths:2,topic:"building"},
        {dimension:"minecraft:the_nether",x:17,z:22,players:3,seconds:400},
        {dimension:"hidden",x:11111,z:1342,players:2,seconds:10,topic:"rare",placed:705,deaths:40}],
      client: [{ day, fps: 72 }], server: [{hour: day+" 05:00", tps:18, p95:11}],
      stages: [{ stage:"MODS_READY", samples:5, medianMs: 125 }],
      releases: [{version:"Сборка 1.2.3",attempts:5}], config:[{setting:"CPU_THREADS",value:12},{setting:"DISABLED_MODS",value:65}],
      surveys: [{ question:"SURVEY_REASON",answer:"GOOD",count:12 }],
      problems: [{ type:"LAUNCH_FAILED",code:"UNKNOWN", count:1 }],
      history: [{ source:"game",type:"OPEN",count:44,first:day,last:next }]
    }
  };
}
function page(t, fetcher = async () => response(report())) {
  const dom = new JSDOM(doc, { url:"https://analytics.example.test/", runScripts:"outside-only" });
  t.after(() => dom.window.close());
  const { window } = dom;
  const { document } = window;
  const $ = selector => document.querySelector(selector);
  const errors = [];
  window.addEventListener("error", event => errors.push(event.error));
  t.after(() => assert.deepEqual(errors, []));
  window.fetch = fetcher;
  window.eval(source);
  async function login() {
    $("#key").value = "private-token";
    $("#login button").click();
    await wait();
  }
  function change(selector,value) {
    $(selector).value = value;
    $(selector).dispatchEvent(new window.Event("change"));
  }
  return { window, $, login, change, nav: id => $('[data-id="' + id + '"]').click() };
}

test("login sends a header only, never persists the secret, and clears the report on an expired key", async t => {
  const calls = [];
  const {window, $, login} = page(t, async (url,options) => {
    calls.push({url,options});
    return calls.length === 1 ? response(report()) : {status:401,ok:false};
  });
  assert.equal(calls.length, 0);
  await login();
  assert.equal(calls[0].url, "/api/overview?days=30");
  assert.equal(calls[0].options.headers.Authorization,"Bearer private-token");
  assert.equal(calls[0].options.redirect, "error");
  assert.equal(calls[0].options.cache, "no-store");
  assert.equal(calls[0].options.credentials, "omit");
  assert.equal($("#key").value,"");
  assert.equal(window.localStorage.length + window.sessionStorage.length,0);
  assert.equal($("#dashboard").hidden,false);
  assert.equal($("#content .metric strong").textContent,"0");
  assert.equal(window.document.documentElement.outerHTML.includes("private-token"),false);
  $("#reload").click();
  await wait();
  assert.equal($("#dashboard").hidden,true);
  assert.equal($("#content").childElementCount,0);
  assert.match($("#auth-status").textContent,/отклонён/);
});

test("referral generator validates, copies and merges existing sources", async t => {
  const data = report();
  data.tables.referrals = [{referral:"post",visits:7,started:4,confirmed:3}];
  const {window, $, login, nav} = page(t,async () => response(data));
  let copied;
  window.navigator.clipboard = {writeText:async value => { copied = value; }};
  await login();
  nav("referrals");
  const create = value => {
    $(".ref-line input").value = value;
    $(".ref-line button").click();
  };
  create("bad tag");
  assert.ok($(".ref-line input[readonly]").parentNode.hidden);
  create("POST");
  assert.equal(window.document.querySelectorAll("tbody tr").length,1);
  assert.match($("tbody").textContent,/75 %/);
  create("Video_2");
  $(".ref-line input[readonly]").parentNode.querySelector("button").click();
  assert.equal(copied,"https://recreated.ru/?ref=video_2");
  nav("overview");
  nav("referrals");
  assert.match($("tbody").textContent,/video_2/);
  $("tbody button").click();
  assert.equal(copied,"https://recreated.ru/?ref=post");
});

test("supports all report pages, missing values, safe DOM and interactive charts", async t => {
  const {window, $, login, nav, change} = page(t);
  await login();
  assert.equal($("#content img"),null);
  assert.equal($("#content .alert").textContent,html);
  assert.equal($("#content .donut strong").textContent, "45 %");
  assert.equal($(".plot svg path"),null, "a missing date breaks the line");
  change(".wide select","sessions");
  $(".cursor").value = 0;
  $(".cursor").dispatchEvent(new window.Event("input"));
  assert.match($(".chart-label").textContent,/Сессии · 1/);
  const tabs = window.document.querySelectorAll("nav button");
  assert.equal(tabs.length,13);
  for (const btn of tabs) {
    btn.click();
    assert.equal($("#heading").textContent,btn.textContent);
    assert.ok($("#content").childElementCount);
    assert.equal($("#content img"),null);
    assert.doesNotMatch($("#content").textContent,/NaN|undefined|\[object Object\]/);
  }
  nav("path");
  assert.match($(".matrix").textContent,/0 %0 из 4/);
  assert.equal($(".matrix tbody tr td:last-child").textContent,"—");
  nav("performance");
  assert.match($(".chart-label").textContent,/TPS · 18/);
  nav("mods");
  assert.match($("#content").textContent,/Действия в интерфейсе/);
});

test("does not display low-sample regions, changes dimension and hourly measure", async t => {
  const { $, login, nav, change } = page(t);
  await login();
  nav("maps");
  assert.doesNotMatch($("#content").textContent,/11111|hidden/);
  change('[aria-label="Измерение"]',"minecraft:the_nether");
  assert.match($(".regions rect").getAttribute("aria-label"),/X 17/);
  change('[aria-label="Значения по часам"]',"activeSeconds");
  $(".heat .hot").click();
  assert.match($(".heat-info").textContent,/Пн · 05:00 UTC · 2 ч/);
});

test("daily share includes idle players and spatial layers keep the three-person threshold", async t => {
  const { $, login, nav, change } = page(t);
  await login();
  assert.match($(".metrics").textContent,/включая AFK/);
  assert.match($(".metrics").textContent,/DAU \/ MAU40 %/);
  nav("maps");
  const layer = '[aria-label="Слой карты"]';
  const topic = '[aria-label="Преобладающая активность"]';
  assert.doesNotMatch($("#content").textContent,/rare|705|11111/);
  change(layer,"seconds");
  assert.match($(".map-key").textContent,/4 мин/);
  change(layer,"placed");
  assert.match($(".regions rect").getAttribute("aria-label"),/Постройки 9/);
  change(topic,"building");
  change(layer,"deaths");
  const table = $('table[aria-label="Регионы"]');
  assert.equal(table.tBodies[0].rows.length,1);
  assert.match(table.textContent,/Строительство/);
  assert.match($(".regions rect").getAttribute("aria-label"),/Смерти 2/);
  change(topic,"engineering");
  assert.match($(".regions rect").getAttribute("aria-label"),/Смерти 0/);
  change('[aria-label="Измерение"]',"minecraft:the_nether");
  assert.equal($(topic).value,"");
  assert.match($("#content").textContent,/для этого слоя пока нет замеров/i);
});

test("search, sort and pagination keep each row attached to its own data", async t => {
  const { window, $, login, nav } = page(t);
  await login();
  nav("cities");
  const rows = () => window.document.querySelectorAll('table[aria-label="Города"] tbody tr');
  assert.equal(rows().length,40);
  $(".more").click();
  assert.equal(rows().length,41);
  $("th:nth-child(5) button").click();
  assert.equal(rows()[0].cells[0].textContent,"Город 40");
  const search = $('input[type="search"]');
  search.value = "город 33";
  search.dispatchEvent(new window.Event("input"));
  assert.equal(rows().length,1);
  assert.equal(rows()[0].cells[4].textContent,"33");
});

test("failed refresh preserves the displayed period, ignores outdated replies and aborts on logout", async t => {
  const queue = [];
  const { $, login } = page(t, async url => url.endsWith("=30") ? response(report()) :
    new Promise(resolve => queue.push(resolve)));
  await login();
  $('[data-days="7"]').click();
  $('[data-days="0"]').click();
  queue[1](response(report(0)));
  await wait();
  queue[0](response(report(7)));
  await wait();
  assert.match($("#range").textContent,/Вся история/);
  $('[data-days="1"]').click();
  queue[2]({status:503,ok:false});
  await wait();
  assert.match($("#notice").textContent,/предыдущие/);
  assert.equal($('[aria-pressed="true"]').dataset.days,"0");
  $('[data-days="7"]').click();
  $("#leave").click();
  queue[3](response(report(7)));
  await wait();
  assert.equal($("#dashboard").hidden,true);
  assert.equal($("#content").childElementCount,0);
});

test("empty history is displayed without synthetic data", async t => {
  const { window, $, login } = page(t, async () => response({...report(),metrics:{}, online:null,tables:{},alerts:[],sync:null}));
  await login();
  assert.equal($("#content .metric strong").textContent,"—");
  for (const btn of window.document.querySelectorAll("nav button")) {
    btn.click();
    assert.doesNotMatch($("#content").textContent,/NaN|undefined|\[object Object\]/);
  }
});

test("price history isolates items, compares versions and keeps old server timing data", async t => {
  const data = report();
  data.tables.server = [{hour:day + " 05:00", mspt:22}];
  const { $, login, nav, change } = page(t, async () => response(data));
  await login();
  nav("economy");
  const picker = '[aria-label="Предмет · Динамика цен"]';
  const panel = $(picker).closest("section");
  assert.match(panel.textContent,/Медианная цена · 17/);
  change(picker,"minecraft:iron_ingot");
  assert.match(panel.textContent,/Медианная цена · 5/);
  nav("versions");
  assert.match($("#content").textContent,/Iris, Replay/);
  nav("performance");
  assert.match($(".chart-label").textContent,/MSPT · 22 мс/);
});

test("cancelled login cannot display a late report", async t => {
  let release;
  const { $, login } = page(t, () => new Promise(resolve => { release = resolve; }));
  await login();
  assert.equal($("#cancel").hidden, false);
  $("#cancel").click();
  release(response(report()));
  await wait();
  assert.equal($("#dashboard").hidden,true);
  assert.equal($("#key").disabled,false);
  assert.equal($("#cancel").hidden,true);
});

test("shows day frequency, measured milestones and only mature D7 retention by city", async t => {
  const data = report();
  data.metrics.players = 8;
  data.tables.frequency = [{activeDays:3, players:2}, {activeDays:1, players:6}];
  data.tables.cities = [
    {city:"Порт", players:4, meanActiveSeconds:600, joins:5, leaves:1, net:4, newPlayers:3, eligibleD7:2, returnedD7:1, retentionD7:50},
    {city:"Залив", eligibleD7:0, returnedD7:0, retentionD7:null}
  ];
  data.tables.milestones = [{step:"FIRST_TRADE", players:2, medianSeconds:8100, medianActiveSeconds:900}];
  const { $, login, nav } = page(t,async () => response(data));
  await login();
  nav("cities");
  assert.match($('table[aria-label="Города"]').textContent,/10 мин/);
  const cohort = $('table[aria-label="Возвращаемость новичков по городам"]').tBodies[0];
  assert.equal(cohort.rows[0].cells[3].textContent,"50 %");
  assert.equal(cohort.rows[1].cells[3].textContent,"—");
  nav("players");
  assert.match($('table[aria-label="Дни в сети"]').textContent,/25 %/);
  nav("path");
  assert.match($('table[aria-label="Первые достижения"]').textContent,/2 ч 15 мин15 мин/);
});

test("displays known hardware values and hides server fields that were never measured", async t => {
  const data = report();
  data.tables.server = [{hour:day+" 12:00", tps:20, trains:0, trackNetworks:2, newChunks:4,
    receivedPps:16, sentPps:24, saveMs:null, kineticNetworks:null}];
  data.tables.config = [{setting:"VRAM_GB",value:12},{setting:"WINDOWS_MAJOR",value:11},
    {setting:"GPU_FAMILY",value:3},{setting:"CPU_AMD",value:1}];
  const { $, login, nav, change } = page(t,async () => response(data));
  await login();
  nav("performance");
  const table = $('table[aria-label="Нагрузка мира и сети"]');
  assert.match(table.textContent,/ПоездаЖД-сети/);
  assert.doesNotMatch(table.textContent,/Сохранение|Кинетические сети/);
  change('[aria-label="Показатель · Сервер по часам"]',"trains");
  assert.match($(".chart-label").textContent,/Поезда · 0/);
  nav("versions");
  assert.match($("#content").textContent,/До 12 ГБ/);
  assert.match($("#content").textContent,/Windows 11/);
  assert.match($("#content").textContent,/Radeon RX/);
  assert.match($("#content").textContent,/Процессор AMD/);
});

test("UI matches the report contract for wealth thresholds, session rhythm and independent versions", async t => {
  const { overview } = await import("../report.mjs");
  const now = Date.parse("2026-11-20T12:00:00Z");
  const ts = now - 86400000;
  const store = {
    state: async () => ({watermark:now,rows:7,lastSuccess:new Date(now).toISOString()}),
    read: source => ({
      boot: [],
      session: [{kind:"CLOSED",ts,amount:3600,player:"a",id:"s"}],
      game: [
        {kind:"WEALTH_DISTRIBUTION",ts,detail:"19:7182:9661:5020"},
        {kind:"WEALTH_DISTRIBUTION",ts:now,detail:"20:5000:6000:3540"},
        {kind:"ECONOMY_TOTALS",ts,detail:"500:200:100"},
        {kind:"ECONOMY_TOTALS",ts:now,detail:"480:200:100"}
      ],
      launcher: [
        {kind:"LAUNCH_CLICK",ts,subject:"x",owner:"a",version:"0.1.30"},
        {kind:"GAME_BUILD",ts,subject:"x",owner:"a",version:"alpha-42"}
      ]
    })[source]
  };
  const data = await overview(store,30,now);
  const { $, login, nav } = page(t,async () => response(data));
  await login();
  nav("economy");
  const wallet = $('table[aria-label="Средства игроков"]');
  assert.equal(wallet.tBodies[0].rows[0].cells[1].textContent,"—");
  assert.equal(wallet.tBodies[0].rows[1].cells[4].textContent,"35,4 %");
  assert.match($('table[aria-label="Срезы экономики"]').textContent,/-20/);
  nav("players");
  assert.match($('table[aria-label="Частота игры"]').textContent,/1 ч/);
  nav("versions");
  assert.match($('table[aria-label="Версии лаунчера"]').textContent,/Лаунчер 0\.1\.30/);
  assert.match($('table[aria-label="Игровые сборки"]').textContent,/Сборка alpha-42/);
});

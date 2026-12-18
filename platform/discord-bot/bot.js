import { existsSync, readFileSync, renameSync, writeFileSync } from 'node:fs';
import { Client, GatewayIntentBits, Events, MessageFlags, SlashCommandBuilder, ChannelType } from 'discord.js';
import { access, ownedCity, syncCities } from './cities.js';

const { CREDENTIALS_DIRECTORY: credentials, DISCORD_GUILD_ID: guildId } = process.env;
const DISCORD_TOKEN = credentials ? readFileSync(credentials + '/discord-token', 'utf8').trim() : process.env.DISCORD_TOKEN;
const secret = credentials ? readFileSync(credentials + '/sync-secret', 'utf8').trim() : process.env.DISCORD_SYNC_SECRET;
if (!DISCORD_TOKEN || !/^\d{17,20}$/.test(guildId) || !(secret?.length >= 32))
  throw new Error('Configure DISCORD_TOKEN, DISCORD_GUILD_ID and DISCORD_SYNC_SECRET');
const file = process.env.DISCORD_STATE || ('cities-' + guildId + '.json');
const data = existsSync(file) ? JSON.parse(readFileSync(file, 'utf8')) : { guildId, cities: {} };
if (data.guildId !== guildId || !data.cities) throw new Error('Wrong Discord state file');
const state = data.cities;
function save() {
  writeFileSync(file + '.tmp', JSON.stringify(data), { mode: 0o600 });
  renameSync(file + '.tmp', file);
}
save();
function report(error) { console.error(new Date().toISOString(), error.name, error.code ?? error.status ?? 'sync failed'); }

async function backend(path, body) {
  const response = await fetch('http://127.0.0.1:8080/api/discord-bot/' + path, {
    method: 'POST', redirect: 'error', signal: AbortSignal.timeout(8000),
    headers: { 'X-Discord-Secret': secret, 'Content-Type': 'application/json' },
    body: JSON.stringify(body)
  });
  if (!response.ok) throw Object.assign(new Error('Backend'), { status: response.status });
  return response.json();
}

const client = new Client({ intents: [GatewayIntentBits.Guilds],
  // A rename cooldown must not hold the revocation queue for minutes.
  rest: { rejectOnRateLimit: limit => Math.max(limit.retryAfter, limit.timeToReset) > 5000 },
  allowedMentions: { parse: [] } });
const commands = [
  new SlashCommandBuilder().setName('link').setDescription('Привязать аккаунт re:created')
    .addStringOption(o => o.setName('code').setDescription('Код из профиля Telegram Mini App').setRequired(true).setMaxLength(11)),
  new SlashCommandBuilder().setName('city').setDescription('Управление городом из его канала')
    .addStringOption(o => o.setName('action').setDescription('Действие владельца').setRequired(true).addChoices(
      { name: 'Переименовать категорию', value: 'category' }, { name: 'Переименовать этот канал', value: 'rename' },
      { name: 'Создать текстовый канал', value: 'text' }, { name: 'Создать голосовой канал', value: 'voice' }))
    .addStringOption(o => o.setName('name').setDescription('Новое название').setRequired(true).setMaxLength(80))
];

let queue = Promise.resolve();
function serialized(action) {
  const result = queue.then(action);
  queue = result.catch(report);
  return result;
}

async function edit(i) {
  const { current, cities } = await backend('roster');
  const channel = i.channel;
  const city = current && ownedCity(cities, state, channel?.parentId, i.user.id);
  if (!city) return 'Команда доступна владельцу в канале своего города при актуальном составе.';
  const entry = state[city.id];
  const action = i.options.getString('action', true);
  const name = i.options.getString('name', true).trim();
  if (!name || /[\p{Cc}\p{Cf}]/u.test(name)) return 'Проверьте название.';
  if (action === 'category') {
    await channel.parent.setName(name);
    entry.custom = true;
    save();
  } else if (action === 'rename') {
    await channel.setName(name);
  } else {
    if (channel.parent.children.cache.size >= 10) return 'В категории уже 10 каналов.';
    await i.guild.channels.create({ name, parent: entry.category,
      type: action === 'voice' ? ChannelType.GuildVoice : ChannelType.GuildText,
      permissionOverwrites: access(i.guild, entry.role) });
  }
  return 'Готово. Доступ остаётся только у жителей города.';
}

client.on(Events.InteractionCreate, async i => {
  if (!i.isChatInputCommand() || i.guildId !== guildId) return;
  try {
    await i.deferReply({ flags: MessageFlags.Ephemeral });
    if (i.commandName === 'link') {
      await backend('claim', { discordId: i.user.id, code: i.options.getString('code', true) });
      await i.editReply('Discord привязан. Роли появятся при следующей синхронизации с игрой.');
    } else if (i.commandName === 'city') await i.editReply(await serialized(() => edit(i)));
  } catch (error) {
    report(error);
    if (i.deferred) await i.editReply(error.status === 409 ? 'Discord уже привязан. Сначала отвяжите его в профиле.'
      : error.status === 400 ? 'Код неверный или истёк. Получите новый в профиле.'
      : 'Не удалось выполнить команду. Попробуйте позже.').catch(report);
  }
});

client.once(Events.ClientReady, async () => {
  const guild = client.guilds.cache.get(guildId);
  if (!guild) throw new Error('Guild unavailable');
  const registered = await guild.commands.fetch();
  for (const command of commands) {
    const old = registered.find(c => c.name === command.name);
    if (!old || !old.equals(command.toJSON())) await guild.commands.create(command);
  }
  console.log('City commands ready');
  let lastCount;
  async function poll() {
    try {
      await serialized(async () => {
        let cities = [];
        try {
          const roster = await backend('roster');
          if (roster.current) cities = roster.cities;
        } catch (error) { report(error); }
        // Persist candidates before granting. After a restart or unlink keep checking
        // each former resident until Discord confirms all managed roles are gone.
        const wanted = new Set(cities.flatMap(c => c.residents.map(r => r.discordId)));
        const tracked = new Set([...(data.tracked ?? []), ...wanted]);
        const managed = Object.values(state).map(e => e.role).filter(Boolean);
        for (const user of tracked) {
          try {
            const member = await guild.members.fetch({ user, force: true });
            if (!wanted.has(user) && !managed.some(id => member.roles.cache.has(id))) tracked.delete(user);
          } catch (error) {
            guild.members.cache.delete(user);
            if (error.code === 10007) tracked.delete(user);
            else report(error);
          }
        }
        if (JSON.stringify(data.tracked) !== JSON.stringify([...tracked])) {
          data.tracked = [...tracked];
          save();
        }
        await syncCities(guild, cities, state, save, report);
        if (cities.length !== lastCount) console.log('Active cities:', lastCount = cities.length);
      });
    } catch { /* reported by serialized */ }
    setTimeout(poll, 20000);
  }
  await poll();
});
client.on(Events.Error, report);
await client.login(DISCORD_TOKEN);

import { ChannelType as Type, OverwriteType, PermissionFlagsBits as P } from 'discord.js';

export function access(guild, roleId) {
  return [
    { id: guild.id, type: OverwriteType.Role, deny: P.ViewChannel },
    { id: roleId, type: OverwriteType.Role, allow: P.ViewChannel | P.ReadMessageHistory |
      P.SendMessages | P.Connect | P.Speak | P.UseApplicationCommands },
    { id: guild.client.user.id, type: OverwriteType.Member, allow: P.ViewChannel |
      P.ManageChannels | P.ManageRoles | P.SendMessages | P.ReadMessageHistory | P.Connect | P.Speak }
  ];
}

async function protect(channel, rules) {
  const existing = channel.permissionOverwrites.cache;
  if (existing.size !== rules.length || rules.some(rule => {
    const old = existing.get(rule.id);
    return old?.type !== rule.type || old.allow.bitfield !== (rule.allow ?? 0n)
      || old.deny.bitfield !== (rule.deny ?? 0n);
  })) await channel.permissionOverwrites.set(rules);
}

export function ownedCity(cities, state, category, user) {
  if (!category) return;
  return cities.find(c => state[c.id]?.category === category &&
    c.residents.some(r => r.discordId === user && r.owner));
}

export async function syncCities(guild, cities, state, save, report) {
  const desired = new Map(cities.map(c => [c.id, new Set(c.residents.map(r => r.discordId))]));
  const blocked = new Set();
  // Revoke across all cities first, including closed cities and unlinked accounts.
  for (const [id, entry] of Object.entries(state)) {
    const role = guild.roles.cache.get(entry.role);
    if (!role) continue;
    for (const member of role.members.values()) {
      if (desired.get(id)?.has(member.id)) continue;
      try { await member.roles.remove(role.id); }
      catch (error) { blocked.add(member.id); report(error); }
    }
  }

  for (const city of cities) {
    try {
      const entry = state[city.id] ??= {};
      const name = Array.from(city.name).slice(0, 80).join('');
      let role = guild.roles.cache.get(entry.role);
      if (!role) {
        role = await guild.roles.create({ name, permissions: [], mentionable: false, hoist: false });
        entry.role = role.id;
        save();
      }
      if (role.name !== name || role.permissions.bitfield !== 0n || role.mentionable || role.hoist)
        await role.edit({ name, permissions: [], mentionable: false, hoist: false });

      const rules = access(guild, role.id);
      let category = guild.channels.cache.get(entry.category);
      if (!category) {
        category = await guild.channels.create({ name, type: Type.GuildCategory, permissionOverwrites: rules });
        entry.category = category.id;
        save();
      }
      await protect(category, rules);
      if (!entry.custom && category.name !== name) await category.setName(name);
      for (const child of category.children.cache.values()) await protect(child, rules);

      for (const [key, label, type] of [['text', 'общий', Type.GuildText], ['voice', 'Голосовой', Type.GuildVoice]]) {
        const channel = guild.channels.cache.get(entry[key]);
        if (channel) {
          if (channel.parentId !== category.id) await channel.setParent(category.id, { lockPermissions: true });
        } else {
          const created = await guild.channels.create({ name: label, type, parent: category.id, permissionOverwrites: rules });
          entry[key] = created.id;
          save();
        }
      }
      for (const user of desired.get(city.id)) {
        const member = guild.members.cache.get(user);
        if (!member || blocked.has(user) || member.roles.cache.has(role.id)) continue;
        try { await member.roles.add(role.id); } catch (error) { report(error); }
      }
    } catch (error) { report(error); }
  }
}

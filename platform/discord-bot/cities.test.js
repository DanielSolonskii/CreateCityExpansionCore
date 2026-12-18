import test from 'node:test';
import assert from 'node:assert/strict';
import { PermissionFlagsBits as P, ChannelType } from 'discord.js';
import { access, ownedCity, syncCities } from './cities.js';

const guild = { id: 'everyone', client: { user: { id: 'bot' } } };
test('private overwrites grant no management to residents', () => {
  const rules = access(guild, 'city');
  assert.equal(rules[0].deny, P.ViewChannel);
  assert.deepEqual(rules.filter(r => (r.allow ?? 0n) & P.ViewChannel).map(r => r.id), ['city','bot']);
  assert.equal(rules[1].allow & (P.ManageChannels | P.ManageRoles | P.Administrator), 0n);
});

test('only the current owner can edit inside the assigned category', () => {
  const city = { id: 'a', residents: [{discordId:'1',owner:true},{discordId:'2',owner:false}] };
  const state = { a: { category: 'A' }, b: { category:'B' } };
  assert.equal(ownedCity([city], state, 'A','1'), city);
  assert.equal(ownedCity([city], state, 'B','1'), undefined);
  assert.equal(ownedCity([city], state, 'A','2'), undefined);
  city.residents[0].owner = false;
  assert.equal(ownedCity([city], state, 'A','1'), undefined);
});

test('creates once, repairs public permissions and revokes before granting a new city', async () => {
  const roles = new Map(), channels = new Map(), members = new Map(), changes = [];
  const server = { ...guild, members: {cache:members},
    roles: {cache:roles, async create(options) {
      const role = { ...options, id:'role'+roles.size, permissions:{bitfield:0n},members:new Map() };
      roles.set(role.id,role);
      return role;
    }},
    channels: {cache:channels, async create(options) {
      const permissions = {async set(rules) {
        this.cache = new Map(rules.map(r => [r.id, {type:r.type, allow:{bitfield:r.allow??0n},deny:{bitfield:r.deny??0n}}]));
      }};
      await permissions.set(options.permissionOverwrites);
      const channel = { ...options, id:'channel'+channels.size, parentId:options.parent,
        children:{cache:new Map()},permissionOverwrites:permissions };
      channels.set(channel.id,channel);
      channels.get(options.parent)?.children.cache.set(channel.id,channel);
      return channel;
    }}
  };
  const member = {id:'player',roles:{cache:new Map(), async add(id) {
    changes.push('+'+id);
    this.cache.set(id,roles.get(id));
    roles.get(id).members.set(member.id,member);
  },async remove(id) {
    changes.push('-'+id);
    this.cache.delete(id);
    roles.get(id).members.delete(member.id);
  }}};
  members.set(member.id,member);
  const a = {id:'a',name:'A',residents:[{discordId:member.id}]}, b = {id:'b',name:'B',residents:[]};
  const state = {};
  const run = cities => syncCities(server,cities,state,()=>{},e=>{throw e;});
  await run([a,b]);
  assert.equal(channels.size,6);
  assert.equal(channels.get(state.a.voice).type,ChannelType.GuildVoice);
  const text = channels.get(state.a.text);
  text.permissionOverwrites.cache.clear();
  await run([a,b]);
  assert.equal(text.permissionOverwrites.cache.get(guild.id).deny.bitfield,P.ViewChannel);
  assert.equal(channels.size,6);
  b.residents = a.residents;
  a.residents = [];
  await run([b,a]);
  await run([]);
  assert.deepEqual(changes,['+role0','-role0','+role1','-role1']);
});

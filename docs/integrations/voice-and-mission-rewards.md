---
title: Voice and mission rewards
parent: Integrations
---

# Optional integrations

## Simple Voice Chat

Install the Bukkit/Paper version of [Simple Voice Chat](https://modrepo.de/minecraft/voicechat/) and its matching client mod. Players with `factions.cmd.voice` can use `/f voice` to join or leave their faction's isolated voice group. The command appears when the voice service is available. Players already in another voice group must leave it first. Groups are hidden and password protected. Configure the voice chat UDP port as described in its [server setup guide](https://modrepo.de/minecraft/voicechat/wiki/self_hosted). Normal proximity chat remains available outside the faction group.

## Mission rewards

Edit `plugins/PvPIndexFactions/integrations.yml` and restart the server. All profiles are disabled by default. Each enabled profile runs its configured console command after a mission reward is committed. The recipient is the highest contributing player, with ties resolved by UUID. The player must be online when the reward is dispatched. System-only missions without contributors receive no external reward.

| Provider | Example reward |
| --- | --- |
| [PlayerPoints](https://github.com/Rosewood-Development/PlayerPoints) | Points |
| [mcMMO](https://wiki.mcmmo.org/en/commands) | Skill levels |
| [CrazyCrates](https://github.com/Crazy-Crew/CrazyCrates) | Virtual keys |
| [ExcellentCrates](https://nightexpressdev.com/excellentcrates/commands/) | Crate keys |
| [EcoSkills](https://hub.auxilor.io/wiki/ecoskills/commands-and-permissions) | Skill experience |
| [LuckPerms](https://luckperms.net/wiki/Command-Usage) | Permission grant |
| [Quests](https://github.com/LMBishop/Quests/blob/master/docs/commands-and-permissions.md) | Quest assignment |
| [Jobs Reborn](https://github.com/Zrips/Jobs) | Job experience |
| [AuraSkills](https://github.com/Archy-X/AuraSkills/wiki/Commands) | Skill experience |
| [CoinsEngine](https://github.com/nulli0n/CoinsEngine-spigot) | Currency |
| [Oraxen](https://docs.oraxen.com/usage/commands) | Custom item |
| [Nexo](https://docs.nexomc.com/general-usage/commands) | Custom item |
| [MythicMobs](https://wiki.mythiccraft.io/mythicmobs/Commands-and-Permissions) | Mythic item |
| [EcoItems](https://hub.auxilor.io/wiki/ecoitems/commands-and-permissions) | Custom item |
| [EcoArmor](https://hub.auxilor.io/wiki/ecoarmor/commands-and-permissions) | Armor set |
| [EcoEnchants](https://hub.auxilor.io/wiki/ecoenchants/commands-and-permissions) | Enchanted book |
| [EcoPets](https://hub.auxilor.io/wiki/ecopets/commands-and-permissions) | Pet experience |
| [AdvancedEnchantments](https://ae.advancedplugins.net/general-information/commands-permissions) | Item |
| [AdvancedCrates](https://modrinth.com/plugin/advancedcrates) | Crate key |
| [ExecutableItems](https://github.com/ssomar1607/Gitbook/blob/main/executableitems/commands-and-permissions.md) | Executable item |

Set `plugin` to the exact Bukkit plugin name, `command` to a trusted console command without a slash, `value` to a provider-specific skill, key, permission, quest or currency ID, and `amount` to a positive integer. Use `{player}`, `{value}` and `{amount}` in the command. An empty `missions` list matches every mission ID. Configure IDs and confirm command syntax against your installed provider version before enabling. Multiple enabled profiles each run once per completion.

External commands are best-effort. They run after the database commit, and a crash, offline player or provider failure can lose the external reward. The faction bank reward remains recorded. Commands are privileged and should only be configured by trusted server owners.

Existing installations keep their configuration. New bundled profiles are available as disabled defaults. To enable one, copy its entry from the jar's `integrations.yml` into the existing `mission-rewards` section and restart. Set the provider's actual item, pet or set ID first. Some profiles award a single set or use the command's configured quantity, so `amount` applies only when the template contains `{amount}`. AdvancedCrates uses a namespaced command to avoid conflicts with other crate plugins.

For Quests, the bundled command uses `quests admin moddata start`. If an existing configuration uses `questadmin give`, update the command and set `value` to a loaded quest ID.

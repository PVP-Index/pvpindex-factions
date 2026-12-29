package com.pvpindex.factions.command.sub;

import java.util.UUID;
import java.util.TreeMap;
import java.util.Map;
import com.github.ezframework.jaloquent.exception.StorageException;
import com.pvpindex.factions.command.CommandContext;
import com.pvpindex.factions.command.CommandGuards;
import com.pvpindex.factions.command.FactionCommand;
import com.pvpindex.factions.service.FactionService;
import com.pvpindex.factions.util.MsgUtil;
import java.util.List;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

/** {@code /f kick <player>} - kick a lower-rank member from your faction. */
public final class CmdKick extends FactionCommand {

    private final FactionService factionService;

    public CmdKick(final FactionService factionService) {
        super("kick");
        setPermission("factions.cmd.kick");
        setDescription("Kick a member from your faction.");
        setRequiredArgs("<player>");
        setRequiresPlayer(true);
        this.factionService = factionService;
    }

    @Override
    protected void perform(final CommandContext ctx) {
        final Player actor = (Player) ctx.getSender();
        if (CommandGuards.requireFaction(actor, factionService).isEmpty()) {
            return;
        }
        if (!CommandGuards.requireOfficerOrAbove(actor, factionService)) {
            return;
        }
        final Player target = Bukkit.getPlayerExact(ctx.arg(0));
        final UUID targetId = target != null ? target.getUniqueId() : findOfflineMember(ctx, actor, ctx.arg(0));
        if (targetId == null) {
            MsgUtil.sendKey(actor, "general.player-not-found",
                "<red>Player <yellow>{name}</yellow> not found.", "name", ctx.arg(0));
            return;
        }
        if (actor.getUniqueId().equals(targetId)) {
            MsgUtil.sendKey(actor, "member.cannot-kick-self", "<red>You cannot kick yourself.");
            return;
        }
        if (factionService.isOwner(targetId)) {
            MsgUtil.sendKey(actor, "member.cannot-kick-leader", "<red>You cannot kick the faction leader.");
            return;
        }
        if (factionService.kickMember(actor.getUniqueId(), targetId)) {
            final String targetName = target == null || target.getName() == null ? ctx.arg(0) : target.getName();
            final String kickerName = actor.getName() == null ? "Unknown" : actor.getName();
            MsgUtil.sendKey(actor, "custom.member.kick-actor", "<yellow>Kicked <white>{player}<yellow>.",
                "player", targetName);
            final String factionName = factionService.getFactionByPlayer(actor.getUniqueId())
                .map(f -> f.getName())
                .orElse("faction");
            if (target != null) {
                MsgUtil.sendKey(target, "member.kicked",
                    "<red>You were kicked from <yellow>{faction}</yellow> by <yellow>{kicker}</yellow>.",
                    "faction", factionName,
                    "kicker", kickerName);
            }
            return;
        }
        final String targetName = target == null || target.getName() == null ? ctx.arg(0) : target.getName();
        MsgUtil.sendKey(actor, "member.not-member", "<red>{player} is not a member of your faction.", "player", targetName);
    }

    @Override
    protected List<String> complete(final CommandContext ctx, final int argIndex) {
        if (argIndex != 0 || !(ctx.getSender() instanceof Player actor)) {
            return List.of();
        }
        return memberNames(ctx, actor).keySet().stream().toList();
    }

    /** Resolves a name against the actor's own roster, so no remote profile lookup is needed. */
    private UUID findOfflineMember(final CommandContext ctx, final Player actor, final String name) {
        return memberNames(ctx, actor).entrySet().stream()
            .filter(entry -> entry.getKey().equalsIgnoreCase(name))
            .map(Map.Entry::getValue)
            .findFirst()
            .orElse(null);
    }

    private Map<String, UUID> memberNames(final CommandContext ctx, final Player actor) {
        final Map<String, UUID> names = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        final var faction = factionService.getFactionByPlayer(actor.getUniqueId());
        if (faction.isEmpty()) {
            return names;
        }
        try {
            for (final var member : ctx.getRepos().players().findByFactionId(faction.get().getId())) {
                final UUID id = UUID.fromString(member.getId());
                final String name = Bukkit.getOfflinePlayer(id).getName();
                if (name != null && !id.equals(actor.getUniqueId())) {
                    names.put(name, id);
                }
            }
        } catch (StorageException e) {
            ctx.getLogger().warning("Failed to list faction members for /f kick: " + e.getMessage());
        }
        return names;
    }
}

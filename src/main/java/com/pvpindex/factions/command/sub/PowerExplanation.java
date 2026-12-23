package com.pvpindex.factions.command.sub;

import com.github.ezframework.jaloquent.exception.StorageException;
import com.pvpindex.factions.command.CommandContext;
import com.pvpindex.factions.data.model.FactionModel;
import com.pvpindex.factions.service.RaidRules;
import com.pvpindex.factions.util.MsgUtil;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Shared explanations for faction capacity and timed protection. */
public final class PowerExplanation {
    private PowerExplanation() { }

    public static List<String> faction(final CommandContext ctx, final FactionModel faction,
            final double power, final int members) throws StorageException {
        final var config = ctx.getConfig();
        final long now = System.currentTimeMillis();
        final var state = config.getFactionFreezeSeconds() > 0 || config.getRaidRecoverySeconds() > 0
                || config.isDtrMode() ? ctx.getRepos().raidStates().state(faction.getId()).orElse(null) : null;
        final List<String> lines = new ArrayList<>();
        final double activePower = !config.isDtrMode() && config.isPowerInactiveExclusionEnabled()
            ? faction.getPowerBoost() + config.factionPowerBonus(faction.getId())
                + ctx.getRepos().players().liveMetrics(faction.getId(),
                now - config.getPowerInactiveDays() * 86_400_000L).activePower() : power;
        final int capacity = config.isDtrMode() ? RaidRules.dtrLandLimit(config, members, faction.getId())
            : config.getLandPerPower() <= 0 ? config.getMaxLand()
                : config.upgrades().claims(faction.getId(), (int) (activePower / config.getLandPerPower()),
                    config.getMaxLand());
        lines.add(MsgUtil.replace(MsgUtil.message(ctx.getSender(), "power-explain.capacity",
            "<gold>Land capacity <white>{capacity} chunks"), "capacity", "" + capacity));
        if (config.isDtrMode()) {
            lines.add(MsgUtil.replace(MsgUtil.message(ctx.getSender(), "power-explain.dtr",
                "<gold>Faction DTR <white>{value}"), "value", format(RaidRules.dtr(state, config, now, faction.getId()))));
        }
        if (state != null && state.getFreezeUntil() > now) {
            lines.add(MsgUtil.replace(MsgUtil.message(ctx.getSender(), "power-explain.freeze",
                "<gold>Regeneration frozen until <white>{time}"),
                "time", Instant.ofEpochMilli(state.getFreezeUntil()).toString()));
        }
        if (state != null && state.getRecoveryUntil() > now && config.getRaidRecoverySeconds() > 0) {
            lines.add(MsgUtil.replace(MsgUtil.message(ctx.getSender(), "power-explain.recovery",
                "<gold>Raid recovery ends <white>{time}"),
                "time", Instant.ofEpochMilli(state.getRecoveryUntil()).toString()));
        }
        return lines;
    }

    public static String format(final double value) {
        return String.format(Locale.ROOT, "%.2f", value);
    }

    public static String regeneration(final CommandContext ctx) {
        return regeneration(ctx, null);
    }

    public static String regeneration(final CommandContext ctx, final String factionId) {
        final var config = ctx.getConfig();
        final double multiplier = config.upgrades().regenerationMultiplier(factionId);
        if (config.isDtrMode()) {
            return MsgUtil.replace(MsgUtil.message(ctx.getSender(), "power-explain.dtr-regen",
                "<gray>DTR recovery <white>{rate}/hour <gray>after freeze"),
                "rate", format(config.getDtrRegenPerHour() * multiplier));
        }
        final String online = config.isPowerSourceRegenOnlineEnabled()
            ? format(config.getPowerSourceRegenOnlineAmount() * multiplier) : "0";
        final String offline = config.isPowerSourceRegenOfflineEnabled()
            ? format(config.getPowerSourceRegenOfflineAmount() * multiplier) : "0";
        return MsgUtil.replace(MsgUtil.message(ctx.getSender(), "power-explain.regen",
            "<gray>Per tick <white>{online} online / {offline} offline <gray>({seconds}s)"),
            "online", online, "offline", offline,
            "seconds", "" + config.getPowerTickIntervalSeconds());
    }
}

package com.pvpindex.factions.command.sub;

import com.github.ezframework.jaloquent.exception.StorageException;
import com.pvpindex.factions.command.CommandContext;
import com.pvpindex.factions.command.FactionCommand;
import com.pvpindex.factions.data.model.FactionModel;
import com.pvpindex.factions.data.model.PlayerModel;
import com.pvpindex.factions.util.MsgUtil;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import org.bukkit.entity.Player;

/** {@code /f map [on|off|once] [--size=<size>]}. */
public final class CmdMap extends FactionCommand {

    static final int MAX_RADIUS = 10;

    public CmdMap() {
        super("map");
        setPermission("factions.cmd.map");
        setDescription("Show or toggle territory map notifications.");
        setOptionalArgs("[on|off|once]", "[--size=<size>]");
        setRequiresPlayer(true);
    }

    @Override
    protected void perform(final CommandContext ctx) {
        final Player player = (Player) ctx.getSender();
        final ParsedCommandArgs parsedArgs = parseArguments(ctx.getArgs(), Set.of("size"));
        if (parsedArgs.hasError()) {
            MsgUtil.send(player, parsedArgs.errorMessage());
            return;
        }
        final List<String> positional = parsedArgs.positionalArgs();
        if (positional.size() > 1) {
            MsgUtil.sendKey(player, "map.error.usage",
                "<red>Usage: /f map [on|off|once] [--size=<size>]");
            return;
        }
        final String mode = positional.isEmpty() ? "" : positional.get(0).toLowerCase();
        Integer parsedSize = null;
        final String sizeArg = parsedArgs.optionValue("size");
        if (sizeArg != null) {
            try {
                parsedSize = Integer.parseInt(sizeArg);
            } catch (NumberFormatException ex) {
                MsgUtil.sendKey(player, "map.error.size-nan",
                    "<red>Map size must be a number.");
                return;
            }
            if (parsedSize > MAX_RADIUS) {
                MsgUtil.sendKey(player, "map.error.size-large",
                    "<red>Map radius must be at most {max}.", "max", String.valueOf(MAX_RADIUS));
                return;
            }
            if (parsedSize < 1) {
                MsgUtil.sendKey(player, "map.error.size-small",
                    "<red>Map size must be at least 1.");
                return;
            }
        }
        try {
            final PlayerModel model = ctx.getRepos().players().findOrCreate(player.getUniqueId().toString());
            if ("on".equals(mode)) {
                model.setTerritoryTitles(true);
                ctx.getRepos().players().save(model);
                MsgUtil.sendKey(player, "map.enabled", "<green>Territory titles enabled.");
                return;
            }
            if ("off".equals(mode)) {
                model.setTerritoryTitles(false);
                ctx.getRepos().players().save(model);
                MsgUtil.sendKey(player, "map.disabled", "<yellow>Territory titles disabled.");
                return;
            }
        } catch (StorageException e) {
            MsgUtil.sendKey(player, "map.error.save-failed",
                "<red>Failed to update map preference.");
            return;
        }
        final int radius = parsedSize != null
            ? parsedSize
            : Math.min(MAX_RADIUS, Math.max(1, ctx.getConfig().getMapOnceRadius()));
        renderOnce(ctx, player, radius);
    }

    @Override
    protected List<String> complete(final CommandContext ctx, final int argIndex) {
        final List<String> args = ctx.getArgs();
        final boolean hasModeArg = args.stream().anyMatch(this::isModeToken);
        final boolean hasSizeArg = args.stream().anyMatch(this::isSizeToken);

        if (argIndex <= 1) {
            final java.util.ArrayList<String> out = new java.util.ArrayList<>();
            if (!hasModeArg) {
                out.addAll(List.of("on", "off", "once"));
            }
            if (!hasSizeArg) {
                out.addAll(List.of("--size=", "--size=1", "--size=2", "--size=3", "--size=4", "--size=5"));
            }
            return out;
        }
        return List.of();
    }

    private boolean isModeToken(final String token) {
        final String lowered = token.toLowerCase();
        return "on".equals(lowered) || "off".equals(lowered) || "once".equals(lowered);
    }

    private boolean isSizeToken(final String token) {
        return token.equalsIgnoreCase("--size") || token.toLowerCase().startsWith("--size=");
    }

    private void renderOnce(final CommandContext ctx, final Player player, final int radius) {
        final int cx = player.getLocation().getChunk().getX();
        final int cz = player.getLocation().getChunk().getZ();
        final int playerY = player.getLocation().getBlockY();
        final String world = player.getWorld().getName();
        final String playerFactionId = resolvePlayerFactionId(ctx, player);
        MsgUtil.sendKey(player, "map.separator",
            "<dark_gray>----------------------------------------");
        MsgUtil.sendKey(player, "map.header",
            "<gold> Territory Map <gray>({world} @ {x}, {z})",
            "world", world, "x", String.valueOf(cx), "z", String.valueOf(cz));
        MsgUtil.sendKey(player, "map.hint",
            "<gray>Use <white>/f map on</white> to keep territory titles enabled.");
        for (int z = cz - radius; z <= cz + radius; z++) {
            final StringBuilder lineBuilder = new StringBuilder("<dark_gray>| ");
            for (int x = cx - radius; x <= cx + radius; x++) {
                lineBuilder.append(cellTag(ctx, world, x, z, cx, cz, playerY, playerFactionId));
                lineBuilder.append("<dark_gray> ");
            }
            lineBuilder.append("<dark_gray>| ");
            MsgUtil.send(player, lineBuilder.toString());
        }
        MsgUtil.sendKey(player, "map.legend",
            "<gray>Legend: <white>\u25a0 <gray>you, <green>\u25a0 <gray>your faction, "
            + "<yellow>\u25a0 <gray>other faction, <aqua>\u25a0 <gray>safezone, "
            + "<red>\u25a0 <gray>warzone, <dark_gray>\u25a0 <gray>wilderness");
        MsgUtil.sendKey(player, "map.separator",
            "<dark_gray>----------------------------------------");
    }

    private String cellTag(
            final CommandContext ctx,
            final String world,
            final int x,
            final int z,
            final int cx,
            final int cz,
            final int playerY,
            final String playerFactionId) {
        final String locationHint = "<gray>Chunk X: <white>" + x + "</white><newline>"
            + "<gray>Chunk Z: <white>" + z + "</white><newline>"
            + "<gray>Player Y: <white>" + playerY + "</white>";
        if (x == cx && z == cz) {
            return "<hover:show_text:'<white>Your current chunk</white><newline>"
                + locationHint + "<newline><dark_gray>Click to refresh map'>"
                + "<click:run_command:'/f map once'><white>\u25a0</white></click></hover>";
        }
        try {
            final Optional<String> owner = ctx.getRepos().board().factionIdAt(world, x, z);
            if (owner.isEmpty()) {
                final String claimCmd = "/f claim at " + x + " " + z;
                return "<hover:show_text:'<gray>Wilderness</gray><newline>"
                    + locationHint + "<newline><green>Click to claim this chunk'>"
                    + "<click:run_command:'" + claimCmd
                    + "'><dark_gray>\u25a0</dark_gray></click></hover>";
            }
            final String factionId = owner.get();
            if (FactionModel.SAFEZONE_ID.equals(factionId)) {
                return "<hover:show_text:'<aqua>Safezone</aqua><newline>"
                    + locationHint + "'><aqua>\u25a0</aqua></hover>";
            }
            if (FactionModel.WARZONE_ID.equals(factionId)) {
                return "<hover:show_text:'<red>Warzone</red><newline>"
                    + locationHint + "'><red>\u25a0</red></hover>";
            }
            final Optional<FactionModel> faction = ctx.getRepos().factions().find(factionId);
            final String factionName = faction.map(FactionModel::getName).orElse("Unknown");
            if (playerFactionId != null && playerFactionId.equals(factionId)) {
                return "<hover:show_text:'<green>Your faction</green><newline>"
                    + "<gray>Faction: <white>" + factionName + "</white><newline>"
                    + locationHint + "<newline><dark_gray>Click for faction info'>"
                    + "<click:suggest_command:'/f info " + factionName
                    + "'><green>\u25a0</green></click></hover>";
            }
            return "<hover:show_text:'<yellow>Claimed land</yellow><newline>"
                + "<gray>Faction: <white>" + factionName + "</white><newline>"
                + locationHint + "<newline><dark_gray>Click for faction info'>"
                + "<click:suggest_command:'/f info " + factionName
                + "'><yellow>\u25a0</yellow></click></hover>";
        } catch (StorageException e) {
            return "<hover:show_text:'<red>Failed to load claim data</red><newline>"
                + locationHint + "'><dark_gray>\u25a0</dark_gray></hover>";
        }
    }

    private String resolvePlayerFactionId(final CommandContext ctx, final Player player) {
        try {
            final Optional<PlayerModel> model = ctx.getRepos().players().find(player.getUniqueId().toString());
            return model.map(PlayerModel::getFactionId).orElse(null);
        } catch (StorageException ignored) {
            return null;
        }
    }

}

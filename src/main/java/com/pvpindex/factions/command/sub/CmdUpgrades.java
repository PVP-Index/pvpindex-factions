package com.pvpindex.factions.command.sub;

import com.github.ezframework.jaloquent.exception.StorageException;
import com.pvpindex.factions.command.CommandContext;
import com.pvpindex.factions.command.FactionCommand;
import com.pvpindex.factions.gui.UpgradeMenu;
import com.pvpindex.factions.service.UpgradeService;
import com.pvpindex.factions.service.UpgradeType;
import com.pvpindex.factions.util.MsgUtil;
import java.util.List;
import java.util.Locale;
import java.util.logging.Level;
import org.bukkit.entity.Player;

/** Open the upgrade menu or purchase a specific level. */
public final class CmdUpgrades extends FactionCommand {
    private final UpgradeMenu menu;
    private final UpgradeService service;

    public CmdUpgrades(final UpgradeMenu menu, final UpgradeService service) {
        super("upgrades");
        this.menu = menu;
        this.service = service;
        setPermission("factions.cmd.upgrades");
        setRequiresPlayer(true);
        setDescription("View and purchase faction upgrades.");
        setOptionalArgs("[buy]", "[power|regeneration|claims|members]");
    }

    @Override
    protected void perform(final CommandContext ctx) {
        final Player player = (Player) ctx.getSender();
        if (ctx.getArgs().isEmpty()) {
            menu.open(player);
            return;
        }
        if (ctx.getArgs().size() != 2 || !"buy".equalsIgnoreCase(ctx.arg(0))) {
            usage(player);
            return;
        }
        try {
            final UpgradeType type = UpgradeType.valueOf(ctx.arg(1).toUpperCase(Locale.ROOT));
            UpgradeMenu.message(player, service.purchase(player.getUniqueId(), type, -1));
        } catch (IllegalArgumentException e) {
            usage(player);
        } catch (StorageException e) {
            ctx.getLogger().log(Level.WARNING, "Could not purchase faction upgrade", e);
            MsgUtil.sendKey(player, "upgrades.failed", "<red>Could not process the upgrade.");
        }
    }

    private void usage(final Player player) {
        MsgUtil.sendKey(player, "upgrades.usage", "<yellow>Usage: /f upgrades buy <power|regeneration|claims|members>");
    }

    @Override
    protected List<String> complete(final CommandContext ctx, final int index) {
        return index == 0 ? List.of("buy") : index == 1
            ? List.of("power", "regeneration", "claims", "members") : List.of();
    }
}

package com.pvpindex.factions.command.sub;

import com.pvpindex.factions.command.CommandContext;
import com.pvpindex.factions.command.FactionCommand;
import com.pvpindex.factions.gui.RolePermissionsMenu;
import org.bukkit.entity.Player;

/** Opens the faction role permissions editor. */
public final class CmdPermissions extends FactionCommand {
    private final RolePermissionsMenu menu;

    public CmdPermissions(final RolePermissionsMenu menu) {
        super("permissions");
        setPermission("factions.cmd.permissions");
        setDescription("Edit faction role permissions.");
        setRequiresPlayer(true);
        this.menu = menu;
    }

    @Override
    protected void perform(final CommandContext ctx) {
        menu.open((Player) ctx.getSender());
    }
}

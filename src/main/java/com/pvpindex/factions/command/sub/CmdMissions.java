package com.pvpindex.factions.command.sub;

import com.pvpindex.factions.command.CommandContext;
import com.pvpindex.factions.command.FactionCommand;
import com.pvpindex.factions.gui.MissionMenu;
import org.bukkit.entity.Player;

/** Opens faction mission progress. */
public final class CmdMissions extends FactionCommand {
    private final MissionMenu menu;

    public CmdMissions(final MissionMenu menu) {
        super("missions");
        this.menu = menu;
        setPermission("factions.cmd.missions");
        setRequiresPlayer(true);
        setDescription("View daily and weekly faction missions.");
    }

    @Override
    protected void perform(final CommandContext ctx) {
        menu.open((Player) ctx.getSender());
    }
}

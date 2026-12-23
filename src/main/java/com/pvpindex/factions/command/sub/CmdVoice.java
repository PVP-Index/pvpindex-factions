package com.pvpindex.factions.command.sub;

import com.pvpindex.factions.command.CommandContext;
import com.pvpindex.factions.command.CommandGuards;
import com.pvpindex.factions.command.FactionCommand;
import com.pvpindex.factions.integration.voice.FactionVoice;
import com.pvpindex.factions.service.FactionService;
import com.pvpindex.factions.util.MsgUtil;
import org.bukkit.entity.Player;

/** Toggle the private faction voice channel when Simple Voice Chat is installed. */
public final class CmdVoice extends FactionCommand {
    private final FactionVoice voice;
    private final FactionService factions;

    public CmdVoice(final FactionVoice voice, final FactionService factions) {
        super("voice");
        this.voice = voice;
        this.factions = factions;
        setPermission("factions.cmd.voice");
        setRequiresPlayer(true);
        setDescription("Join or leave your faction voice channel.");
    }

    @Override
    protected void perform(final CommandContext ctx) {
        final Player player = (Player) ctx.getSender();
        final var faction = CommandGuards.requireFaction(player, factions).orElse(null);
        if (faction == null) {
            return;
        }
        final var result = voice.toggle(player.getUniqueId(), faction.getId(), faction.getName());
        switch (result) {
            case JOINED -> MsgUtil.sendKey(player, "voice.joined", "<gold>Factions <gray>· <green>Faction voice joined.");
            case LEFT -> MsgUtil.sendKey(player, "voice.left", "<gold>Factions <gray>· <yellow>Faction voice left.");
            case UNAVAILABLE -> MsgUtil.sendKey(player, "voice.unavailable",
                "<gold>Factions <gray>· <red>Connect to Simple Voice Chat first.");
            case OTHER_GROUP -> MsgUtil.sendKey(player, "voice.other-group",
                "<gold>Factions <gray>· <yellow>Leave your current voice group first.");
            default -> throw new IllegalStateException("Unexpected voice result");
        }
    }
}

package com.pvpindex.factions.command.sub;

import com.pvpindex.factions.command.CommandContext;
import com.pvpindex.factions.command.CommandGuards;
import com.pvpindex.factions.command.FactionCommand;
import com.pvpindex.factions.service.AnnouncementService;
import com.pvpindex.factions.scheduler.TaskScheduler;
import com.pvpindex.factions.service.FactionService;
import com.pvpindex.factions.util.MsgUtil;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.entity.Player;

/** Sends a single announcement to the current faction members. */
public final class CmdAnnouncement extends FactionCommand {
    private final FactionService factions;
    private final TaskScheduler scheduler;

    public CmdAnnouncement(final FactionService factions, final TaskScheduler scheduler) {
        super("announce");
        setPermission("factions.cmd.announce");
        setDescription("Send a one-time announcement to faction members.");
        setOptionalArgs("<message>");
        setRequiresPlayer(true);
        this.factions = factions;
        this.scheduler = scheduler;
    }

    @Override
    protected void perform(final CommandContext ctx) {
        final Player player = (Player) ctx.getSender();
        final var faction = CommandGuards.requireFaction(player, factions);
        if (faction.isEmpty() || !CommandGuards.requireOfficerOrAbove(player, factions)) {
            return;
        }
        final String text = String.join(" ", ctx.getArgs()).trim();
        if (text.isEmpty() || text.length() > 250) {
            MsgUtil.sendKey(player, "announcement.usage", "<red>Usage: /f announce <message> (max 250 characters)");
            return;
        }
        final String safeText = MiniMessage.miniMessage().escapeTags(text);
        final String message = MsgUtil.replace(
            MsgUtil.message("announcement.message", "<gold>Faction announcement: <white>{text}"),
            "text", safeText);
        final boolean sent = AnnouncementService.send(scheduler, ctx.getRepos(), ctx.getLogger(),
            faction.get().getId(), message);
        MsgUtil.sendKey(player, sent ? "announcement.sent" : "announcement.partial",
            sent ? "<green>Announcement sent to faction members." : "<red>Some deliveries failed. Check the server log.");
    }
}

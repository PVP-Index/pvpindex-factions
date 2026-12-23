package com.pvpindex.factions.data;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.pvpindex.factions.command.TestDatabase;
import com.pvpindex.factions.data.model.InvitationModel;
import com.pvpindex.factions.data.repository.InvitationRepository;
import org.junit.jupiter.api.Test;

class InvitationExpiryTest {

    @Test
    void queriesOnlyExpiredInvitationsInBoundedPages() throws Exception {
        try (var db = TestDatabase.h2()) {
            final var invites = new InvitationRepository(db.store());
            for (int i = 1; i <= 4; i++) {
                final var invite = new InvitationModel("invite-" + i);
                invite.setFactionId("faction");
                invite.setInviteeId("invitee-" + i);
                invite.setInviterId("inviter");
                invite.setCreatedAt(i * 100L);
                invites.save(invite);
            }
            final var first = invites.findCreatedAtOrBefore(300, 2);
            assertEquals(2, first.size());
            invites.deleteAll(first.stream().map(InvitationModel::getId).toList());
            final var second = invites.findCreatedAtOrBefore(300, 2);
            assertEquals(1, second.size());
            assertEquals("invite-3", second.get(0).getId());
        }
    }
}

package com.pvpindex.factions.integration.voice;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import de.maxhenkel.voicechat.api.Group;
import de.maxhenkel.voicechat.api.VoicechatConnection;
import de.maxhenkel.voicechat.api.VoicechatServerApi;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class FactionVoiceTest {
    @Test
    void unavailableWithoutConnection() {
        final var voice = new FactionVoice();
        assertEquals(FactionVoice.Result.UNAVAILABLE, voice.toggle(UUID.randomUUID(), "f", "Test"));
    }

    @Test
    void createsIsolatedHiddenGroupAndLeavesIt() {
        final var voice = new FactionVoice();
        final var api = mock(VoicechatServerApi.class);
        final var connection = mock(VoicechatConnection.class);
        final var builder = mock(Group.Builder.class, org.mockito.Answers.RETURNS_SELF);
        final var group = mock(Group.class);
        final UUID player = UUID.randomUUID();
        when(api.getConnectionOf(player)).thenReturn(connection);
        when(connection.isConnected()).thenReturn(true);
        when(api.groupBuilder()).thenReturn(builder);
        when(builder.build()).thenReturn(group);
        when(group.getId()).thenReturn(UUID.randomUUID());
        voice.initialize(api);
        assertEquals(FactionVoice.Result.JOINED, voice.toggle(player, "f", "Test"));
        verify(builder).setHidden(true);
        verify(builder).setType(Group.Type.ISOLATED);
        verify(builder).setPassword(anyString());
        verify(connection).setGroup(group);
        when(connection.getGroup()).thenReturn(group);
        assertEquals(FactionVoice.Result.LEFT, voice.toggle(player, "f", "Test"));
        verify(connection).setGroup(null);
    }

    @Test
    void doesNotDisruptOtherGroups() {
        final var voice = new FactionVoice();
        final var api = mock(VoicechatServerApi.class);
        final var connection = mock(VoicechatConnection.class);
        final var group = mock(Group.class);
        final UUID player = UUID.randomUUID();
        when(api.getConnectionOf(player)).thenReturn(connection);
        when(connection.isConnected()).thenReturn(true);
        when(connection.getGroup()).thenReturn(group);
        when(group.getId()).thenReturn(UUID.randomUUID());
        voice.initialize(api);
        assertEquals(FactionVoice.Result.OTHER_GROUP, voice.toggle(player, "f", "Test"));
    }

    @Test
    void removesFormerFactionVoiceOnMergeJoin() {
        final var voice = new FactionVoice();
        final var api = mock(VoicechatServerApi.class);
        final var connection = mock(VoicechatConnection.class);
        final var builder = mock(Group.Builder.class, org.mockito.Answers.RETURNS_SELF);
        final var group = mock(Group.class);
        final UUID player = UUID.randomUUID();
        when(api.getConnectionOf(player)).thenReturn(connection);
        when(connection.isConnected()).thenReturn(true);
        when(api.groupBuilder()).thenReturn(builder);
        when(builder.build()).thenReturn(group);
        when(group.getId()).thenReturn(UUID.randomUUID());
        voice.initialize(api);
        voice.toggle(player, "old", "Old");
        when(connection.getGroup()).thenReturn(group);
        final var faction = new com.pvpindex.factions.data.model.FactionModel("new");
        voice.onJoin(new com.pvpindex.factions.event.FactionJoinEvent(faction, player));
        verify(connection).setGroup(null);
    }

}

package ch.mcserver.goliath.player;

import java.util.UUID;

public record KickMessage(UUID playerUuid, String reason) {
}

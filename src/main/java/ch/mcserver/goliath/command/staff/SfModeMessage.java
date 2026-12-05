package ch.mcserver.goliath.command.staff;

import java.util.UUID;

public record SfModeMessage(UUID playerUuid, boolean enabled) {
}

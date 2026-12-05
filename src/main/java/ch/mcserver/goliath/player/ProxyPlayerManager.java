package ch.mcserver.goliath.player;

import ch.mcserver.goliath.Goliath;
import com.velocitypowered.api.proxy.Player;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;

import java.util.ArrayList;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public class ProxyPlayerManager {

    private static final Map<UUID, ProxyPlayerObject> players = new ConcurrentHashMap<>();

    public static void addPlayer(ProxyPlayerObject playerObject) {
        players.put(playerObject.getUuid(), playerObject);
    }

    public static ProxyPlayerObject getPlayer(UUID uuid) {
        return players.get(uuid);
    }

    public static boolean hasPlayer(UUID uuid) {
        return players.containsKey(uuid);
    }

    public static void removePlayer(UUID uuid) {
        players.remove(uuid);
    }

    public static void loadPlayer(Player player) {
        UUID uuid = player.getUniqueId();

        try {
            ProxyPlayerObject playerObject = Goliath.playerRepository.loadPlayer(uuid);

            if (playerObject == null) {
                long now = System.currentTimeMillis();

                playerObject = new ProxyPlayerObject(
                        uuid,
                        player.getUsername(),
                        false,
                        0.1f,
                        now,
                        now,
                        new ArrayList<>()
                );

                Goliath.playerRepository.create(playerObject);
            } else if (!playerObject.getUsername().equals(player.getUsername())) {
                Goliath.playerRepository.updateUsername(uuid, player.getUsername());
                playerObject.setUsername(player.getUsername());
            }

            addPlayer(playerObject);

        } catch (Exception exception) {
            Goliath.LOGGER.error("Failed to load player data for {}", uuid, exception);

            player.disconnect(Component.text(
                    "Your player data could not be loaded.",
                    NamedTextColor.RED
            ));
        }
    }

    public static void unloadPlayer(Player player) {
        removePlayer(player.getUniqueId());
    }
}
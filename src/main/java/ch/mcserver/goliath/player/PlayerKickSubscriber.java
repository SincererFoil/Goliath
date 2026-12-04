package ch.mcserver.goliath.player;

import ch.mcserver.goliath.Goliath;
import ch.mcserver.goliath.database.redis.RedisManager;
import com.google.gson.Gson;
import com.velocitypowered.api.proxy.ProxyServer;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.gson.GsonComponentSerializer;
import redis.clients.jedis.Jedis;
import redis.clients.jedis.JedisPubSub;

import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class PlayerKickSubscriber {

    private static final String CHANNEL = "goliath:player:kick";

    private final RedisManager redisManager;
    private final ProxyServer proxy;
    private final Gson gson = new Gson();
    private final ExecutorService executor = Executors.newSingleThreadExecutor();

    private volatile JedisPubSub subscriber;

    public PlayerKickSubscriber(RedisManager redisManager, ProxyServer proxy) {
        this.redisManager = redisManager;
        this.proxy = proxy;
    }

    public void start() {
        executor.execute(() -> {
            try (Jedis jedis = redisManager.getConnection()) {
                subscriber = new JedisPubSub() {
                    @Override
                    public void onMessage(String channel, String json) {
                        try {
                            KickMessage message = gson.fromJson(json, KickMessage.class);
                            if (message == null || message.playerUuid() == null || message.reason() == null || message.reason().isBlank()) {
                                Goliath.LOGGER.warn("Invalid player kick message received.");
                                return;
                            }

                            Component reason = GsonComponentSerializer.gson().deserialize(message.reason());

                            proxy.getPlayer(message.playerUuid()).ifPresent(player -> player.disconnect(reason));
                        } catch (Exception exception) {
                            Goliath.LOGGER.error("Failed to process player kick message.", exception);
                        }
                    }
                };
                jedis.subscribe(subscriber, CHANNEL);

            } catch (Exception exception) {
                Goliath.LOGGER.error("Player kick subscriber stopped.", exception);
            }
        });
    }

    public void shutdown() {
        JedisPubSub current = subscriber;
        if (current != null && current.isSubscribed()) {
            current.unsubscribe();
        }
        executor.shutdownNow();
    }

}
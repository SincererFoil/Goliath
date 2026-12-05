package ch.mcserver.goliath.player;

import ch.mcserver.goliath.player.punishments.PlayerPunishment;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

public class ProxyPlayerObject {

    private UUID uuid;

    private String username;

    private boolean sfmode;

    private float flySpeed;

    private long firstJoin;
    private long lastJoin;

    private List<PlayerPunishment> punishments = new ArrayList<>();

    public ProxyPlayerObject(
            UUID uuid,
            String username,
            boolean sfmode,
            float flySpeed,
            long firstJoin,
            long lastJoin,
            List<PlayerPunishment> punishments
    ) {

        this.uuid = uuid;
        this.username = username;

        this.sfmode = sfmode;
        this.flySpeed = flySpeed;

        this.firstJoin = firstJoin;
        this.lastJoin = lastJoin;

        if (punishments != null) {
            this.punishments = punishments;
        }
    }

    public UUID getUuid() {
        return uuid;
    }

    public void setUuid(UUID uuid) {
        this.uuid = uuid;
    }

    public String getUsername() {
        return username;
    }

    public void setUsername(String username) {
        this.username = username;
    }

    public boolean isSfmode() {
        return sfmode;
    }

    public void setSfmode(boolean sfmode) {
        this.sfmode = sfmode;
    }

    public float getFlySpeed() {
        return flySpeed;
    }

    public void setFlySpeed(float flySpeed) {
        this.flySpeed = flySpeed;
    }

    public long getFirstJoin() {
        return firstJoin;
    }

    public void setFirstJoin(long firstJoin) {
        this.firstJoin = firstJoin;
    }

    public long getLastJoin() {
        return lastJoin;
    }

    public void setLastJoin(long lastJoin) {
        this.lastJoin = lastJoin;
    }

    public List<PlayerPunishment> getPunishments() {
        return punishments;
    }

    public void setPunishments(List<PlayerPunishment> punishments) {
        this.punishments = punishments;
    }

    public void removePunishment(PlayerPunishment punishment) {
        this.punishments.remove(punishment);
    }
}
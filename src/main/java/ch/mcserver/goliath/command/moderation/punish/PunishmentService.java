package ch.mcserver.goliath.command.moderation.punish;

import ch.mcserver.goliath.Goliath;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.*;
import java.util.concurrent.TimeUnit;

public class PunishmentService {

    public PunishmentResult punishPlayer(UUID playerUuid, String reason, String bannedBy, String banId) {
        return punishPlayer(playerUuid, reason, bannedBy, banId, null);
    }

    public PunishmentResult punishPlayer(UUID playerUuid, String reason, String bannedBy, String banId, String staffNote) {

        Objects.requireNonNull(playerUuid, "playerUuid");
        Objects.requireNonNull(reason, "reason");

        if (bannedBy == null || bannedBy.isBlank() || bannedBy.length() > 64) {
            throw new IllegalArgumentException("Invalid punishment issuer.");
        }

        if (banId == null || banId.isBlank() || banId.length() > 36) {
            throw new IllegalArgumentException("Invalid ban ID.");
        }

        String rawReason = reason.toLowerCase(Locale.ROOT);

        if (!durations.containsKey(rawReason)) {
            throw new IllegalArgumentException("Unknown punishment reason: " + rawReason);
        }

        String banText = punishmentText.get(rawReason);

        if (banText == null) {
            throw new IllegalArgumentException("Missing punishment text for: " + rawReason);
        }

        boolean isWiped = wipes.getOrDefault(rawReason, false);
        boolean isPermanent = Set.of("autopunish", "make-a-ticket", "botting", "anticheat", "alt-limit", "ratting", "account-compromised").contains(rawReason);

        PunishmentResult result;
        PunishEvent event;

        try (Connection connection = openConnection()) {
            connection.setAutoCommit(false);

            try {
                String username;

                try (PreparedStatement statement = connection.prepareStatement("SELECT name FROM players WHERE uuid = ? FOR UPDATE")) {
                    statement.setString(1, playerUuid.toString());

                    try (ResultSet resultSet = statement.executeQuery()) {
                        if (!resultSet.next()) {
                            throw new IllegalArgumentException("This player has never logged in to the server.");
                        }

                        username = resultSet.getString("name");
                    }
                }

                try (PreparedStatement statement = connection.prepareStatement("SELECT player_uuid FROM player_punishments WHERE ban_id = ? FOR UPDATE")) {
                    statement.setString(1, banId);

                    try (ResultSet resultSet = statement.executeQuery()) {
                        if (resultSet.next()) {
                            if (!playerUuid.toString().equalsIgnoreCase(resultSet.getString("player_uuid"))) {
                                throw new IllegalArgumentException("Ban ID already belongs to another player.");
                            }

                            connection.rollback();
                            return null;
                        }
                    }
                }

                int offendCount;

                try (PreparedStatement statement = connection.prepareStatement("SELECT reason FROM player_punishments WHERE player_uuid = ?")) {
                    statement.setString(1, playerUuid.toString());
                    offendCount = 1;

                    try (ResultSet resultSet = statement.executeQuery()) {
                        while (resultSet.next()) {
                            if (banText.equals(resultSet.getString("reason"))) {
                                offendCount++;
                            }
                        }
                    }
                }

                long banTime = durations.get(rawReason) * offendCount;
                ZonedDateTime createdAt = ZonedDateTime.now(ZoneId.of("Europe/Zurich"));
                ZonedDateTime expiresAt = isPermanent ? null : createdAt.plusSeconds(banTime / 1000);

                try (PreparedStatement statement = connection.prepareStatement(
                        """
                        INSERT INTO player_punishments(
                            player_uuid, offense_level, reason, punished_by,
                            created_at, expires_at, wiped, staff_note,
                            ban_id, permanent, active
                        ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                        """
                )) {
                    statement.setString(1, playerUuid.toString());
                    statement.setInt(2, offendCount);
                    statement.setString(3, banText);
                    statement.setString(4, bannedBy);
                    statement.setTimestamp(5, Timestamp.valueOf(createdAt.toLocalDateTime()));
                    statement.setTimestamp(6, expiresAt == null ? null : Timestamp.valueOf(expiresAt.toLocalDateTime()));
                    statement.setBoolean(7, isWiped);
                    statement.setString(8, staffNote);
                    statement.setString(9, banId);
                    statement.setBoolean(10, isPermanent);
                    statement.setBoolean(11, true);
                    statement.executeUpdate();
                }

                String durationText;

                if (banTime < TimeUnit.DAYS.toMillis(1)) {
                    long hours = TimeUnit.MILLISECONDS.toHours(banTime);
                    durationText = hours + (hours == 1 ? " hour" : " hours");
                } else {
                    long days = TimeUnit.MILLISECONDS.toDays(banTime);
                    durationText = days + (days == 1 ? " day" : " days");
                }

                result = new PunishmentResult(username, banText, durationText, offendCount, isPermanent);

                event = new PunishEvent(
                        playerUuid,
                        banText,
                        bannedBy,
                        banId,
                        expiresAt == null ? null : expiresAt.toInstant().toEpochMilli(),
                        createdAt.toInstant().toEpochMilli()
                );

                connection.commit();
            } catch (SQLException | RuntimeException exception) {
                try {
                    connection.rollback();
                } catch (SQLException rollbackException) {
                    exception.addSuppressed(rollbackException);
                }

                throw exception;
            }
        } catch (SQLException exception) {
            throw new IllegalStateException("Failed to save punishment for " + playerUuid, exception);
        }

        Goliath.getInstance().getPunishRedisService().publish(event);

        return result;
    }

    private Connection openConnection() throws SQLException {
        String host = Goliath.config.node("mysql", "host").getString("127.0.0.1");
        int port = Goliath.config.node("mysql", "port").getInt(3306);
        String database = Goliath.config.node("mysql", "database").getString("goliath");
        String username = Goliath.config.node("mysql", "username").getString("goliath");
        String password = Goliath.config.node("mysql", "password").getString("");

        return DriverManager.getConnection("jdbc:mysql://" + host + ":" + port + "/" + database + "?useSSL=false&serverTimezone=UTC&allowPublicKeyRetrieval=true", username, password);
    }

    public record PunishmentResult(String username, String banText, String durationText, int offendCount, boolean permanent) {
    }

    public static final HashMap<String, Long> durations = new HashMap<>() {{
        put("autopunish", 30L * 24 * 60 * 60 * 1000);

        put("botting", 30L * 24 * 60 * 60 * 1000);
        put("ban-evading", 30L * 24 * 60 * 60 * 1000);
        put("bug-abuse", 14L * 24 * 60 * 60 * 1000);
        put("cross-trading", 30L * 24 * 60 * 60 * 1000);
        put("cheating", 14L * 24 * 60 * 60 * 1000);
        put("custom-cheat-client", 60L * 24 * 60 * 60 * 1000);
        put("anticheat", 60L * 24 * 60 * 60 * 1000);
        put("advertising", 60L * 24 * 60 * 60 * 1000);
        put("advertising-cheat-client", 60L * 24 * 60 * 60 * 1000);
        put("advertising-irl-trade", 60L * 24 * 60 * 60 * 1000);
        put("alt-limit", 20L * 60 * 60 * 60  * 1000);
        put("auto-chat-filter", 30L * 24 * 60 * 60 * 1000);
        put("doxing", 365L * 24 * 60 * 60 * 1000);
        put("duping", 365L * 24 * 60 * 60 * 1000);

        put("external-gambling", 60L * 24 * 60 * 60 * 1000);
        put("flooding-chat", 1L * 24 * 60 * 60 * 1000);
        put("gambling-ownership", 90L * 24 * 60 * 60 * 1000);

        put("hacking", 60L * 24 * 60 * 60 * 1000);
        put("make-a-ticket", 30L * 24 * 60 * 60 * 1000);

        put("mute-evasion", 14L * 24 * 60 * 60 * 1000);
        put("macro-scripts", 7L * 24 * 60 * 60 * 1000);
        put("macros", 7L * 24 * 60 * 60 * 1000);

        put("invite-rewards", 14L * 24 * 60 * 60 * 1000);
        put("invite-rewards-ownership", 30L * 24 * 60 * 60 * 1000);

        put("radar/minimap", 30L * 24 * 60 * 60 * 1000);
        put("ratting", 365L * 24 * 60 * 60 * 1000);

        put("soundboard-proximity", 7L * 24 * 60 * 60 * 1000);
        put("spam-chat", 1L * 24 * 60 * 60 * 1000);

        put("streaming-advertising-rat-clients", 365L * 24 * 60 * 60 * 1000);
        put("streaming-cheat-client-pvp", 30L * 24 * 60 * 60 * 1000);
        put("streaming-just-hack-client-no-advantage", 14L * 24 * 60 * 60 * 1000);

        put("suicide-encouragement-proximity", 30L * 24 * 60 * 60 * 1000);
        put("toxicity/hate/harassment-in-chat-sign", 7L * 24 * 60 * 60 * 1000);
        put("xray/esp/baritone", 60L * 24 * 60 * 60 * 1000);

        put("racism-in-chat-sign", 30L * 24 * 60 * 60 * 1000);
        put("proximity-racism", 30L * 24 * 60 * 60 * 1000);
        put("proximity-toxicity/hate/harassment", 7L * 24 * 60 * 60 * 1000);

        put("lying-to-staff", 14L * 24 * 60 * 60 * 1000);

        put("irl-trade/boosting", 60L * 24 * 60 * 60 * 1000);
        put("irl-trading-ownership", 365L * 24 * 60 * 60 * 1000);

        put("inappropriate-skin", 12L * 60 * 60 * 1000);
        put("inappropriate-name", 1L * 24 * 60 * 60 * 1000);
        put("inappropriate-map-art", 7L * 24 * 60 * 60 * 1000);
        put("inappropriate-proximity", 7L * 24 * 60 * 60 * 1000);
        put("inappropriate-language", 3L * 24 * 60 * 60 * 1000);
        put("inappropriate-builds", 14L * 24 * 60 * 60 * 1000);

        put("health-indicators", 14L * 24 * 60 * 60 * 1000);

        put("xray", 30L * 24 * 60 * 60 * 1000);
        put("esp", 60L * 24 * 60 * 60 * 1000);
        put("baritone", 30L * 24 * 60 * 60 * 1000);
    }};

    public static final HashMap<String, String> punishmentText = new HashMap<>() {{
        put("autopunish", "&f&l Your account has been placed on hold.\n &7 We need to chat with you about something \n \n &7 Please open a ticket in the Mcserver SMP Discord \n &7 abd we'll get you back as soon as possible!");
        put("ban-evading", "You are temporarily banned for joining on another account while being banned.");
        put("botting", "You are permanently banned for botting.");
        put("bug-abuse", "You are temporarily banned for abusing a bug/issue.");
        put("cross-trading", "You are temporarily banned for cross trading.");
        put("cheating", "You are temporarily banned for cheating.");
        put("custom-cheat-client", "You are temporarily banned for using a custom cheat client.");
        put("doxing", "You are temporarily banned for doxing.");
        put("duping", "You are temporarily banned for duplicating items.");

        put("external-gambling", "You are temporarily banned for external gambling.");
        put("flooding-chat", "You are temporarily muted for flooding chat.");
        put("gambling-ownership", "You are temporarily banned for gambling ownership.");

        put("hacking", "You are temporarily banned for hacking.");
        put("make-a-ticket", "&f&l Your account has been placed on hold.\n &7 We need to chat with you about something \n \n &7 Please open a ticket in the Mcserver SMP Discord \n &7 abd we'll get you back as soon as possible!");

        put("mute-evasion", "You are temporarily banned for mute evasion.");
        put("macro-scripts", "You are temporarily banned for using macros or scripts.");
        put("macros", "You are temporarily banned for using macros or scripts.");

        put("invite-rewards", "You are temporarily banned for invite rewards abuse.");
        put("invite-rewards-ownership", "You are temporarily banned for invite rewards ownership.");

        put("radar/minimap", "You are temporarily banned for using radar or minimap modifications.");
        put("ratting", "&c Your account appears to have been compromised.\n It may have been used for malicious or suspicious activity. Your account has been permanently banned for security reasons.\n \n &c If you would like to play on Mcserver SMP again, &c please create a new Minecraft account.");
        put("account-compromised", "&c Your account was compromised and was involved in using malicious methods to access or exploit other accounts.\n \n &c As long as you are banned on another account, you may create another account if you wish to play on SMP again.");

        put("soundboard-proximity", "You are temporarily muted for soundboard abuse in proximity chat.");
        put("spam-chat", "You are temporarily muted for spamming chat.");

        put("streaming-advertising-rat-clients", "You are temporarily banned for advertising rat clients while streaming.");
        put("streaming-cheat-client-pvp", "You are temporarily banned for streaming cheat client gameplay.");
        put("streaming-just-hack-client-no-advantage", "You are temporarily banned for streaming a hack client.");

        put("suicide-encouragement-proximity", "You are temporarily banned for encouraging suicide.");
        put("toxicity/hate/harassment-in-chat-sign", "You are temporarily muted for toxicity, hate speech or harassment.");
        put("xray/esp/baritone", "You are temporarily banned for the use of X-Ray, ESP or baritone.");

        put("racism-in-chat-sign", "You are temporarily banned for racism.");
        put("proximity-racism", "You are temporarily banned for racial slurs in voice chat.");
        put("proximity-toxicity/hate/harassment", "You are temporarily muted for toxicity, hate speech or harassment.");

        put("lying-to-staff", "You are temporarily banned for lying to staff.");

        put("irl-trade/boosting", "You are temporarily banned for trading server items for real life goods or services.");
        put("irl-trading-ownership", "You are temporarily banned for trading server items for real life goods or services.");

        put("inappropriate-skin", "You are temporarily banned for having an inappropriate skin. Please change it before joining again.");
        put("inappropriate-name", "You are temporarily banned for having an inappropriate name. Please change it before joining again.");
        put("inappropriate-map-art", "You are temporarily banned for having inappropriate map art.");
        put("inappropriate-proximity", "You are temporarily muted for inappropriate proximity chat.");
        put("inappropriate-language", "You are temporarily muted for inappropriate language.");
        put("inappropriate-builds", "You are temporarily banned for creating inappropriate builds.");

        put("health-indicators", "You are temporarily banned for using health indicators.");

        put("xray", "You are temporarily banned for the use of X-Ray.");
        put("esp", "You are temporarily banned for the use of ESP.");
        put("baritone", "You are temporarily banned for the use of baritone.");
    }};

    public static final HashMap<String, Boolean> wipes = new HashMap<>() {{
        put("autopunish", false);

        put("botting", true);
        put("ban-evading", true);
        put("bug-abuse", false);
        put("cross-trading", true);
        put("cheating", true);
        put("doxing", true);
        put("duping", true);

        put("external-gambling", true);
        put("flooding-chat", false);
        put("gambling-ownership", true);

        put("hacking", true);
        put("make-a-ticket", false);

        put("mute-evasion", false);
        put("macro-scripts", true);
        put("macros", true);

        put("invite-rewards", false);
        put("invite-rewards-ownership", true);

        put("radar/minimap", true);
        put("ratting", true);

        put("soundboard-proximity", false);
        put("spamming-chat", false);

        put("streaming-advertising-rat-clients", true);
        put("streaming-cheat-client-pvp", true);
        put("streaming-just-hack-client-no-advantage", false);

        put("suicide-encouragement-proximity", true);
        put("toxicity/hate/harassment-in-chat-sign", false);
        put("xray/esp/baritone", true);

        put("racism-in-chat-sign", true);
        put("proximity-racism", true);
        put("proximity-toxicity/hate/harassment", false);

        put("lying-to-staff", false);

        put("irl-trade/boosting", true);
        put("irl-trading-ownership", true);

        put("inappropriate-skin", false);
        put("inappropriate-name", false);
        put("inappropriate-map-art", false);
        put("inappropriate-proximity", false);
        put("inappropriate-language", false);
        put("inappropriate-builds", false);

        put("health-indicators", false);

        put("xray", true);
        put("esp", true);
        put("baritone", true);
    }};
}

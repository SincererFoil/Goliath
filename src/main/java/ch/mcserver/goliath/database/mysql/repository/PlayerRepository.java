package ch.mcserver.goliath.database.mysql.repository;

import ch.mcserver.goliath.database.mysql.MySQLManager;
import ch.mcserver.goliath.player.ProxyPlayerObject;
import ch.mcserver.goliath.player.punishments.PlayerPunishment;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

public class PlayerRepository {

    private final MySQLManager mySQLManager;
    private static final ZoneId ZONE = ZoneId.of("Europe/Zurich");

    public PlayerRepository(MySQLManager mySQLManager) {
        this.mySQLManager = mySQLManager;
    }

    public boolean exists(UUID uuid) {
        try (Connection connection = mySQLManager.getConnection();
             PreparedStatement statement = connection.prepareStatement(
                     "SELECT 1 FROM players WHERE uuid = ?"
             )) {

            statement.setString(1, uuid.toString());

            try (ResultSet resultSet = statement.executeQuery()) {
                return resultSet.next();
            }
        } catch (SQLException exception) {
            throw new IllegalStateException("Failed to check player " + uuid, exception);
        }
    }

    public boolean existsByUsername(String name) {
        try (Connection connection = mySQLManager.getConnection();
             PreparedStatement statement = connection.prepareStatement(
                     "SELECT 1 FROM players WHERE name = ?"
             )) {

            statement.setString(1, name);

            try (ResultSet resultSet = statement.executeQuery()) {
                return resultSet.next();
            }
        } catch (SQLException exception) {
            throw new IllegalStateException("Failed to check player name " + name, exception);
        }
    }

    public ProxyPlayerObject loadPlayer(UUID uuid) {
        try (Connection connection = mySQLManager.getConnection();
             PreparedStatement statement = connection.prepareStatement(
                     """
                     SELECT p.uuid, p.name, p.first_join, p.last_join,
                            o.sfmode, o.fly_speed
                     FROM players p
                     LEFT JOIN player_options o ON o.player_uuid = p.uuid
                     WHERE p.uuid = ?
                     """
             )) {

            statement.setString(1, uuid.toString());

            try (ResultSet resultSet = statement.executeQuery()) {
                if (!resultSet.next()) {
                    return null;
                }

                if (resultSet.getString("sfmode") == null) {
                    throw new IllegalStateException("Missing player_options for " + uuid);
                }

                return new ProxyPlayerObject(
                        uuid,
                        resultSet.getString("name"),
                        resultSet.getBoolean("sfmode"),
                        resultSet.getFloat("fly_speed"),
                        resultSet.getLong("first_join"),
                        resultSet.getLong("last_join"),
                        loadPunishments(uuid)
                );
            }
        } catch (SQLException exception) {
            throw new IllegalStateException("Failed to load player " + uuid, exception);
        }
    }

    public ProxyPlayerObject loadPlayerByUsername(String username) {
        UUID uuid;

        try (Connection connection = mySQLManager.getConnection();
             PreparedStatement statement = connection.prepareStatement(
                     "SELECT uuid FROM players WHERE name = ?"
             )) {

            statement.setString(1, username);

            try (ResultSet resultSet = statement.executeQuery()) {
                if (!resultSet.next()) {
                    return null;
                }

                uuid = UUID.fromString(resultSet.getString("uuid"));
            }
        } catch (SQLException exception) {
            throw new IllegalStateException("Failed to load player " + username, exception);
        }

        return loadPlayer(uuid);
    }

    public ArrayList<PlayerPunishment> loadPunishments(UUID uuid) {
        ArrayList<PlayerPunishment> punishments = new ArrayList<>();

        try (Connection connection = mySQLManager.getConnection();
             PreparedStatement statement = connection.prepareStatement(
                     "SELECT * FROM player_punishments WHERE player_uuid = ? ORDER BY created_at DESC"
             )) {

            statement.setString(1, uuid.toString());

            try (ResultSet resultSet = statement.executeQuery()) {
                while (resultSet.next()) {
                    Timestamp createdAtTimestamp = resultSet.getTimestamp("created_at");
                    Timestamp expiresAtTimestamp = resultSet.getTimestamp("expires_at");

                    punishments.add(new PlayerPunishment(
                            resultSet.getInt("offense_level"),
                            resultSet.getString("reason"),
                            null,
                            resultSet.getString("punished_by"),
                            createdAtTimestamp.toLocalDateTime().atZone(ZONE),
                            expiresAtTimestamp == null
                                    ? null
                                    : expiresAtTimestamp.toLocalDateTime().atZone(ZONE),
                            resultSet.getBoolean("wiped"),
                            resultSet.getString("staff_note"),
                            resultSet.getString("ban_id"),
                            resultSet.getBoolean("permanent"),
                            resultSet.getBoolean("active")
                    ));
                }
            }

            return punishments;
        } catch (SQLException exception) {
            throw new IllegalStateException("Failed to load punishments for " + uuid, exception);
        }
    }

    public void create(ProxyPlayerObject playerObject) {
        UUID uuid = playerObject.getUuid();

        try (Connection connection = mySQLManager.getConnection()) {
            connection.setAutoCommit(false);

            try {
                try (PreparedStatement statement = connection.prepareStatement(
                        "INSERT INTO players (uuid, name, first_join, last_join) VALUES (?, ?, ?, ?)"
                )) {
                    statement.setString(1, uuid.toString());
                    statement.setString(2, playerObject.getUsername());
                    statement.setLong(3, playerObject.getFirstJoin());
                    statement.setLong(4, playerObject.getLastJoin());
                    statement.executeUpdate();
                }

                try (PreparedStatement statement = connection.prepareStatement(
                        """
                        INSERT INTO player_options (player_uuid, sfmode, fly_speed)
                        VALUES (?, ?, ?)
                        """
                )) {
                    statement.setString(1, uuid.toString());
                    statement.setBoolean(2, playerObject.isSfmode());
                    statement.setFloat(3, playerObject.getFlySpeed());
                    statement.executeUpdate();
                }

                for (String table : List.of("player_balances", "player_settings", "player_stats")) {
                    try (PreparedStatement statement = connection.prepareStatement(
                            "INSERT INTO " + table + " (player_uuid) VALUES (?)"
                    )) {
                        statement.setString(1, uuid.toString());
                        statement.executeUpdate();
                    }
                }

                connection.commit();

            } catch (Exception exception) {
                connection.rollback();
                throw exception;
            }
        } catch (Exception exception) {
            throw new IllegalStateException("Failed to create player " + uuid, exception);
        }
    }

    public void updateUsername(UUID uuid, String username) {
        try (Connection connection = mySQLManager.getConnection();
             PreparedStatement statement = connection.prepareStatement(
                     "UPDATE players SET name = ? WHERE uuid = ?"
             )) {

            statement.setString(1, username);
            statement.setString(2, uuid.toString());
            statement.executeUpdate();
        } catch (SQLException exception) {
            throw new IllegalStateException("Failed to update username for " + uuid, exception);
        }
    }

    public void updateSfmode(UUID uuid, boolean sfmode) {
        try (Connection connection = mySQLManager.getConnection();
             PreparedStatement statement = connection.prepareStatement(
                     "UPDATE player_options SET sfmode = ? WHERE player_uuid = ?"
             )) {

            statement.setBoolean(1, sfmode);
            statement.setString(2, uuid.toString());
            statement.executeUpdate();
        } catch (SQLException exception) {
            throw new IllegalStateException("Failed to update SF mode for " + uuid, exception);
        }
    }

    public void updateFlySpeed(UUID uuid, float flySpeed) {
        try (Connection connection = mySQLManager.getConnection();
             PreparedStatement statement = connection.prepareStatement(
                     "UPDATE player_options SET fly_speed = ? WHERE player_uuid = ?"
             )) {

            statement.setFloat(1, flySpeed);
            statement.setString(2, uuid.toString());
            statement.executeUpdate();
        } catch (SQLException exception) {
            throw new IllegalStateException("Failed to update fly speed for " + uuid, exception);
        }
    }

    public void save(ProxyPlayerObject playerObject) {
        savePlayerDataOnly(playerObject);

        for (PlayerPunishment punishment : playerObject.getPunishments()) {
            savePunishment(playerObject.getUuid(), punishment);
        }
    }

    public void savePlayerDataOnly(ProxyPlayerObject playerObject) {
        try (Connection connection = mySQLManager.getConnection();
             PreparedStatement statement = connection.prepareStatement(
                     "UPDATE players SET name = ?, last_join = ? WHERE uuid = ?"
             )) {

            statement.setString(1, playerObject.getUsername());
            statement.setLong(2, playerObject.getLastJoin());
            statement.setString(3, playerObject.getUuid().toString());
            statement.executeUpdate();
        } catch (SQLException exception) {
            throw new IllegalStateException("Failed to save player " + playerObject.getUuid(), exception);
        }
    }

    public void savePunishment(UUID playerUuid, PlayerPunishment punishment) {
        try (Connection connection = mySQLManager.getConnection();
             PreparedStatement statement = connection.prepareStatement(
                     """
                     INSERT INTO player_punishments(
                         player_uuid, offense_level, reason, punished_by,
                         created_at, expires_at, wiped, staff_note,
                         ban_id, permanent, active
                     ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                     ON DUPLICATE KEY UPDATE
                         offense_level = VALUES(offense_level),
                         reason = VALUES(reason),
                         punished_by = VALUES(punished_by),
                         created_at = VALUES(created_at),
                         expires_at = VALUES(expires_at),
                         wiped = VALUES(wiped),
                         staff_note = VALUES(staff_note),
                         permanent = VALUES(permanent),
                         active = VALUES(active)
                     """
             )) {

            statement.setString(1, playerUuid.toString());
            statement.setInt(2, punishment.getOffenseLevel());
            statement.setString(3, punishment.getReason());
            statement.setString(4, punishment.getPunishedBy());
            statement.setTimestamp(5, Timestamp.valueOf(punishment.getCreatedAt().toLocalDateTime()));

            if (punishment.getExpiresAt() == null) {
                statement.setTimestamp(6, null);
            } else {
                statement.setTimestamp(6, Timestamp.valueOf(punishment.getExpiresAt().toLocalDateTime()));
            }

            statement.setBoolean(7, punishment.isWiped());
            statement.setString(8, punishment.getStaffNote());
            statement.setString(9, punishment.getBanId());
            statement.setBoolean(10, punishment.isPermanent());
            statement.setBoolean(11, punishment.isActive());

            statement.executeUpdate();
        } catch (SQLException exception) {
            throw new IllegalStateException("Failed to save punishment for " + playerUuid, exception);
        }
    }

    public List<String> getAllUsernames() {
        List<String> usernames = new ArrayList<>();

        try (Connection connection = mySQLManager.getConnection();
             PreparedStatement statement = connection.prepareStatement(
                     "SELECT name FROM players"
             );
             ResultSet resultSet = statement.executeQuery()) {

            while (resultSet.next()) {
                usernames.add(resultSet.getString("name"));
            }

            return usernames;
        } catch (SQLException exception) {
            throw new IllegalStateException("Failed to load player names", exception);
        }
    }

    public List<String> getAllPunishedUsernames() {
        List<String> usernames = new ArrayList<>();

        try (Connection connection = mySQLManager.getConnection();
             PreparedStatement statement = connection.prepareStatement(
                     """
                     SELECT DISTINCT p.name
                     FROM players p
                     INNER JOIN player_punishments pp ON pp.player_uuid = p.uuid
                     """
             );
             ResultSet resultSet = statement.executeQuery()) {

            while (resultSet.next()) {
                usernames.add(resultSet.getString("name"));
            }

            return usernames;
        } catch (SQLException exception) {
            throw new IllegalStateException("Failed to load punished player names", exception);
        }
    }
}
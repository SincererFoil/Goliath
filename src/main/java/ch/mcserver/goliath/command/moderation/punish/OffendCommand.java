package ch.mcserver.goliath.command.moderation.punish;

import ch.mcserver.goliath.Goliath;
import ch.mcserver.goliath.database.mysql.repository.PlayerRepository;
import ch.mcserver.goliath.player.ProxyPlayerObject;
import com.velocitypowered.api.command.SimpleCommand;
import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.proxy.ProxyServer;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;

import java.time.Duration;
import java.util.*;

public class OffendCommand implements SimpleCommand {

    private final PunishmentService punishmentService = new PunishmentService();

    public static final HashMap<String, Long> durations = PunishmentService.durations;
    public static final HashMap<String, String> punishmentText = PunishmentService.punishmentText;
    public static final HashMap<String, Boolean> wipes = PunishmentService.wipes;

    public OffendCommand(ProxyServer proxy) {
    }

    public static String formatDuration(Duration duration) {
        long days = duration.toDays();
        long hours = duration.toHoursPart();
        long minutes = duration.toMinutesPart();

        return days + " Days " + hours + " Hours " + minutes + " Minutes";
    }

    @Override
    public void execute(Invocation invocation) {
        String[] args = invocation.arguments();
        String staffName = checkOffendSource(invocation);

        if (args.length < 2) {
            invocation.source().sendMessage(Component.text(
                    "Wrong Usage: /offend <player> <reason> [note: <staff-note>]",
                    NamedTextColor.RED
            ));
            return;
        }

        String targetName = args[0];
        String staffNote = null;

        if (args.length >= 3) {
            String noteInput = String.join(" ", Arrays.copyOfRange(args, 2, args.length));
            int noteIndex = noteInput.toLowerCase(Locale.ROOT).indexOf("note:");

            if (noteIndex >= 0) {
                staffNote = noteInput.substring(noteIndex + "note:".length()).trim();

                if (staffNote.isEmpty()) {
                    staffNote = null;
                }
            }
        }

        try {
            PlayerRepository playerRepository = Goliath.playerRepository;

            if (!playerRepository.existsByUsername(targetName)) {
                invocation.source().sendMessage(Component.text(
                        "This player has never logged in to the server.",
                        NamedTextColor.RED
                ));
                return;
            }

            ProxyPlayerObject targetObject = playerRepository.loadPlayerByUsername(targetName);

            if (targetObject == null) {
                invocation.source().sendMessage(Component.text("This player has never logged in to the server.", NamedTextColor.RED));
                return;
            }

            PunishmentService.PunishmentResult result = punishmentService.punishPlayer(
                    targetObject.getUuid(),
                    args[1],
                    staffName,
                    BanIdGenerator.generateBanId(),
                    staffNote
            );

            if (result == null) {
                invocation.source().sendMessage(Component.text("This ban ID has already been processed.", NamedTextColor.RED));
                return;
            }

            invocation.source().sendMessage(Component.text(
                    "Punishment executed with success. Offension: " + result.offendCount(),
                    NamedTextColor.RED
            ));

            if (result.permanent()) {
                invocation.source().sendMessage(Component.text("Permanently banned player ", NamedTextColor.RED).append(Component.text(result.username(), NamedTextColor.WHITE)).append(Component.text(" with reason:", NamedTextColor.RED)));
            } else {
                invocation.source().sendMessage(
                        Component.text("Temporarily banned player ", NamedTextColor.RED)
                                .append(Component.text(result.username(), NamedTextColor.WHITE))
                                .append(Component.text(" for ", NamedTextColor.RED))
                                .append(Component.text(result.durationText(), NamedTextColor.WHITE))
                                .append(Component.text(" with reason:", NamedTextColor.RED))
                );
            }

            Component chatBanText = result.banText().contains("&") ? LegacyComponentSerializer.legacyAmpersand().deserialize(result.banText()) : Component.text(result.banText(), NamedTextColor.WHITE);

            invocation.source().sendMessage(chatBanText);
        } catch (IllegalArgumentException exception) {
            invocation.source().sendMessage(Component.text(exception.getMessage(), NamedTextColor.RED));
        } catch (Exception exception) {
            Goliath.LOGGER.error("Failed to execute offend for " + targetName, exception);
            invocation.source().sendMessage(Component.text("Failed to execute punishment. Check the server log.", NamedTextColor.RED));
        }
    }

    private String checkOffendSource(Invocation invocation) {
        if (invocation.source() instanceof Player player) {
            return player.getUsername();
        }

        return "Console";
    }

    @Override
    public List<String> suggest(Invocation invocation) {
        String[] args = invocation.arguments();

        if (args.length == 0) {
            return Goliath.getInstance().getNetworkPlayerRegistry().getOnlinePlayerNames().stream()
                    .toList();
        }

        if (args.length == 1) {
            String input = args[0].toLowerCase();

            return Goliath.getInstance().getNetworkPlayerRegistry().getOnlinePlayerNames().stream()
                    .filter(name -> ((String) name).toLowerCase().startsWith(input)).toList();
        }

        if (args.length == 2) {
            String input = args[1].toLowerCase();

            return durations.keySet().stream()
                    .filter(key -> key.toLowerCase().startsWith(input))
                    .sorted()
                    .toList();
        }

        return List.of();
    }

    @Override
    public boolean hasPermission(Invocation invocation) {
        return invocation.source().hasPermission("goliath.staff.offend");
    }
}
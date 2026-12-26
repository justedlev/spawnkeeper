package io.github.justedlev.spawnkeeper.server;

import io.github.justedlev.spawnkeeper.files.PropertiesFile;
import io.github.justedlev.spawnkeeper.files.ServerLayout;
import io.vavr.control.Try;

import java.io.IOException;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.nio.file.Path;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * The network address on which a server accepts players.
 *
 * @param ip the address of one network interface, or an empty string for all of them
 */
public record ServerAddress(String ip, int port) {

    public static final int DEFAULT_PORT = 25565;
    static final int HIGHEST_PORT = 65535;

    private static final String BYTE = "(25[0-5]|2[0-4]\\d|1?\\d?\\d)";
    private static final Pattern NUMERIC = Pattern.compile(BYTE + "(\\." + BYTE + "){3}|.*:.*");

    /** Reads the address from {@code server.properties}. What is missing or unreadable has its default value. */
    public static ServerAddress of(Path directory) {
        Map<String, String> properties = Try.of(() -> PropertiesFile.read(ServerLayout.properties(directory)))
                .recover(IOException.class, e -> Map.of())
                .get();
        return new ServerAddress(properties.getOrDefault("server-ip", "").trim(),
                parsePort(properties.get("server-port")));
    }

    /** Whether two servers with these addresses cannot run at the same time. */
    boolean conflictsWith(ServerAddress other) {
        // With port 0, the system chooses a free port.
        return port != 0 && port == other.port && overlaps(ip, other.ip);
    }

    private static int parsePort(String value) {
        return Try.of(() -> Integer.parseInt(value))
                .recover(NumberFormatException.class, e -> DEFAULT_PORT)
                .get();
    }

    private static boolean overlaps(String first, String second) {
        if (first.isEmpty() || second.isEmpty() || first.equalsIgnoreCase(second)) {
            return true;
        }
        Optional<InetAddress> firstAddress = parseIp(first);
        Optional<InetAddress> secondAddress = parseIp(second);
        return firstAddress.filter(InetAddress::isAnyLocalAddress).isPresent()
                || secondAddress.filter(InetAddress::isAnyLocalAddress).isPresent()
                || firstAddress.isPresent() && firstAddress.equals(secondAddress);
    }

    /** Returns nothing for host names: looking them up could block the interface for a long time. */
    static Optional<InetAddress> parseIp(String ip) {
        String numeric = ip.equalsIgnoreCase("localhost") ? "127.0.0.1" : ip;
        if (!NUMERIC.matcher(numeric).matches()) {
            return Optional.empty();
        }
        return Try.of(() -> InetAddress.getByName(numeric))
                .map(Optional::of)
                .recover(UnknownHostException.class, e -> Optional.empty())
                .get();
    }

}

package io.github.justedlev.spawnkeeper.server;

import java.net.Inet4Address;
import java.net.InetAddress;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * An address that players can enter in Minecraft to join a server.
 *
 * @param adapter the name of the network adapter, or an empty string if the address does not come from one
 */
public record PlayerAddress(Kind kind, String host, int port, String adapter) {

    public enum Kind {
        /** Works in the network of this computer. */
        NETWORK,
        /** Works only on this computer. */
        COMPUTER,
        /** The only address at which the server accepts players, because of {@code server-ip}. */
        SERVER_IP
    }

    /**
     * Returns the addresses of a server, the most useful one first. There are none if the port is unknown, because the
     * system chooses it, or cannot exist.
     *
     * @param network the addresses of this computer, the most useful one first
     */
    public static List<PlayerAddress> of(ServerAddress server, List<LocalNetwork.Address> network) {
        int port = server.port();
        if (port < 1 || port > ServerAddress.HIGHEST_PORT) {
            return List.of();
        }
        Optional<InetAddress> ip = ServerAddress.parseIp(server.ip());
        if (!server.ip().isEmpty() && ip.filter(InetAddress::isAnyLocalAddress).isEmpty()) {
            Kind kind = ip.filter(InetAddress::isLoopbackAddress).isPresent() ? Kind.COMPUTER : Kind.SERVER_IP;
            return List.of(new PlayerAddress(kind, server.ip(), port, ""));
        }
        // With 0.0.0.0, the server does not accept players over IPv6.
        boolean onlyVersion4 = ip.filter(Inet4Address.class::isInstance).isPresent();
        return Stream.concat(
                network.stream()
                        .filter(address -> !onlyVersion4 || address.ip() instanceof Inet4Address)
                        .map(address -> new PlayerAddress(Kind.NETWORK, host(address.ip()), port, address.adapter())),
                Stream.of(new PlayerAddress(Kind.COMPUTER, "localhost", port, ""))).toList();
    }

    /** The address as players enter it. Minecraft adds the default port itself. */
    public String text() {
        if (port == ServerAddress.DEFAULT_PORT) {
            return host;
        }
        // Otherwise the port would look like a part of an IPv6 address.
        return (host.contains(":") && !host.startsWith("[") ? "[" + host + "]" : host) + ":" + port;
    }

    /** Java adds the adapter of this computer to some IPv6 addresses, which means nothing on another one. */
    private static String host(InetAddress ip) {
        return ip.getHostAddress().replaceFirst("%.*", "");
    }

}

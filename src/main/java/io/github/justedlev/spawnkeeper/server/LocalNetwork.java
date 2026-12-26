package io.github.justedlev.spawnkeeper.server;

import lombok.AccessLevel;
import lombok.NoArgsConstructor;

import java.io.IOException;
import java.net.DatagramSocket;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.InterfaceAddress;
import java.net.NetworkInterface;
import java.net.SocketException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/** Finds the addresses at which other computers can reach this one. */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class LocalNetwork {

    /** Names of adapters that belong to a VPN, a container, or a virtual machine, on Linux and on Windows. */
    private static final Pattern VIRTUAL = Pattern.compile(
            "^(docker|podman|cni|br-|veth|virbr|lxc|lxd|vmnet|vboxnet|tun|tap|wg|zt|tailscale|ham\\d)"
                    + "|virtual|vethernet|vmware|hyper-v|vpn|tap-windows|wireguard|wintun|tailscale|zerotier|hamachi",
            Pattern.CASE_INSENSITIVE);

    /** @param adapter the name of the network adapter, as the system shows it */
    public record Address(String adapter, InetAddress ip) {
    }

    /** @param virtual whether it probably does not lead to the network of the computer itself */
    record Adapter(String name, boolean virtual, List<InetAddress> addresses) {
    }

    private record Candidate(Adapter adapter, InetAddress ip) {
    }

    /** Returns the most useful address first. This can take a while, above all on Windows. */
    public static List<Address> find() throws SocketException {
        List<Adapter> adapters = new ArrayList<>();
        for (NetworkInterface adapter : Collections.list(NetworkInterface.getNetworkInterfaces())) {
            if (adapter.isUp() && !adapter.isLoopback()) {
                String title = Optional.ofNullable(adapter.getDisplayName()).orElse(adapter.getName());
                adapters.add(new Adapter(title, adapter.isPointToPoint() || isVirtual(adapter.getName(), title),
                        adapter.getInterfaceAddresses().stream().map(InterfaceAddress::getAddress).toList()));
            }
        }
        return sort(adapters, defaultAddress());
    }

    static boolean isVirtual(String name, String title) {
        return VIRTUAL.matcher(name).find() || VIRTUAL.matcher(title).find();
    }

    /**
     * Prefers, in this order: real adapters over virtual ones, the address the system uses by default, IPv4 over IPv6,
     * and private addresses. A VPN often becomes the default connection, so that alone does not decide.
     *
     * @param defaultAddress the address the system uses for connections to other networks, or null if there is none
     */
    static List<Address> sort(List<Adapter> adapters, InetAddress defaultAddress) {
        return adapters.stream()
                .flatMap(adapter -> usable(adapter).map(ip -> new Candidate(adapter, ip)))
                .sorted(Comparator.comparing((Candidate candidate) -> candidate.adapter().virtual())
                        .thenComparing(candidate -> !candidate.ip().equals(defaultAddress))
                        .thenComparing(candidate -> !(candidate.ip() instanceof Inet4Address))
                        .thenComparing(candidate -> !candidate.ip().isSiteLocalAddress()))
                .map(candidate -> new Address(candidate.adapter().name(), candidate.ip()))
                .toList();
    }

    /** An adapter usually has several IPv6 addresses, which change. One is enough, and only if there is no IPv4. */
    private static Stream<InetAddress> usable(Adapter adapter) {
        // Players cannot use link-local addresses: IPv6 ones need the name of an adapter on the player's own computer,
        // and IPv4 ones mean that the network did not assign an address.
        List<InetAddress> usable = adapter.addresses().stream()
                .filter(ip -> !ip.isLoopbackAddress() && !ip.isLinkLocalAddress() && !ip.isAnyLocalAddress())
                .toList();
        List<InetAddress> version4 = usable.stream().filter(Inet4Address.class::isInstance).toList();
        return version4.isEmpty() ? usable.stream().limit(1) : version4.stream();
    }

    /**
     * Asks the system which address it would use for a connection. Connecting a datagram socket sends nothing, and the
     * destination is reserved for documentation, so it does not belong to anyone.
     */
    private static InetAddress defaultAddress() {
        try (DatagramSocket socket = new DatagramSocket()) {
            socket.connect(new InetSocketAddress(InetAddress.getByAddress(new byte[] {(byte) 192, 0, 2, 1}), 9));
            return socket.getLocalAddress();
        } catch (IOException e) {
            // There is no connection to other networks, but a local one is still possible.
            return null;
        }
    }

}

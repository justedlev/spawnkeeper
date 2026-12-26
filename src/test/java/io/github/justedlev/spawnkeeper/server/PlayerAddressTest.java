package io.github.justedlev.spawnkeeper.server;

import io.github.justedlev.spawnkeeper.Configuration;
import io.github.justedlev.spawnkeeper.files.Eula;
import io.github.justedlev.spawnkeeper.model.ServerProfile;
import io.github.justedlev.spawnkeeper.server.LocalNetwork.Adapter;
import io.github.justedlev.spawnkeeper.server.LocalNetwork.Address;
import io.github.justedlev.spawnkeeper.server.PlayerAddress.Kind;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

@Timeout(30)
class PlayerAddressTest {

    private static InetAddress ip(String text) {
        try {
            return InetAddress.getByName(text);
        } catch (UnknownHostException e) {
            throw new IllegalArgumentException(text, e);
        }
    }

    private static Adapter adapter(String name, String... addresses) {
        return new Adapter(name, false, Stream.of(addresses).map(PlayerAddressTest::ip).toList());
    }

    private static Adapter virtual(String name, String... addresses) {
        return new Adapter(name, true, adapter(name, addresses).addresses());
    }

    private static List<String> sorted(String defaultAddress, Adapter... adapters) {
        return LocalNetwork.sort(List.of(adapters), defaultAddress == null ? null : ip(defaultAddress)).stream()
                .map(address -> address.ip().getHostAddress())
                .toList();
    }

    private static List<String> texts(String serverIp, int port, String... network) {
        return PlayerAddress.of(new ServerAddress(serverIp, port),
                        Stream.of(network).map(address -> new Address("LAN", ip(address))).toList())
                .stream()
                .map(PlayerAddress::text)
                .toList();
    }

    @Test
    void addsOnlyOtherPorts() {
        assertEquals(List.of("192.168.1.5", "localhost"), texts("", 25565, "192.168.1.5"));
        assertEquals(List.of("192.168.1.5:25566", "localhost:25566"), texts("", 25566, "192.168.1.5"));
    }

    @Test
    void tellsWhereAddressesWork() {
        assertEquals(List.of(new PlayerAddress(Kind.NETWORK, "192.168.1.5", 25565, "LAN"),
                        new PlayerAddress(Kind.COMPUTER, "localhost", 25565, "")),
                PlayerAddress.of(new ServerAddress("", 25565), List.of(new Address("LAN", ip("192.168.1.5")))));
    }

    @Test
    void offersOnlyThisComputerWithoutNetwork() {
        assertEquals(List.of(), sorted(null));
        assertEquals(List.of("localhost:25570"), texts("", 25570));
    }

    @ParameterizedTest
    @CsvSource({
            "10.0.0.7, 25565, 10.0.0.7, SERVER_IP",
            "10.0.0.7, 25570, 10.0.0.7:25570, SERVER_IP",
            "mc.invalid, 25570, mc.invalid:25570, SERVER_IP",
            "fd00::7, 25565, fd00::7, SERVER_IP",
            "fd00::7, 25570, [fd00::7]:25570, SERVER_IP",
            "[fd00::7], 25570, [fd00::7]:25570, SERVER_IP",
            "127.0.0.1, 25570, 127.0.0.1:25570, COMPUTER",
            "localhost, 25565, localhost, COMPUTER",
            "::1, 25570, [::1]:25570, COMPUTER"})
    void usesOnlyServerIp(String serverIp, int port, String text, Kind kind) {
        List<PlayerAddress> addresses = PlayerAddress.of(new ServerAddress(serverIp, port),
                List.of(new Address("LAN", ip("192.168.1.5"))));
        assertEquals(1, addresses.size());
        assertEquals(text, addresses.getFirst().text());
        assertEquals(kind, addresses.getFirst().kind());
    }

    @Test
    void serverIpCanMeanAllAddresses() {
        assertEquals(List.of("192.168.1.5", "localhost"), texts("0.0.0.0", 25565, "192.168.1.5", "fd00::5"));
        assertEquals(List.of("192.168.1.5", "fd00:0:0:0:0:0:0:5", "localhost"),
                texts("::", 25565, "192.168.1.5", "fd00::5"));
    }

    @Test
    void writesIpv6AddressesForOtherComputers() throws Exception {
        assertEquals("[fd00:0:0:0:0:0:0:5]:25566", texts("", 25566, "fd00::5").getFirst());
        InetAddress scoped = Inet6Address.getByAddress(null, ip("fd00::5").getAddress(), 3);
        assertEquals("fd00:0:0:0:0:0:0:5", PlayerAddress.of(new ServerAddress("", 25565),
                List.of(new Address("LAN", scoped))).getFirst().text());
    }

    @ParameterizedTest
    @CsvSource({"0", "-1", "65536"})
    void hasNoAddressWithoutKnownPort(int port) {
        assertEquals(List.of(), texts("", port, "192.168.1.5"));
        assertEquals(List.of(), texts("10.0.0.7", port, "192.168.1.5"));
    }

    @Test
    void prefersTheDefaultConnection() {
        assertEquals(List.of("192.168.1.5", "10.0.0.7"),
                sorted("192.168.1.5", adapter("eth0", "10.0.0.7"), adapter("wlan0", "192.168.1.5")));
        assertEquals(List.of("10.0.0.7", "192.168.1.5"),
                sorted(null, adapter("eth0", "10.0.0.7"), adapter("wlan0", "192.168.1.5")));
    }

    @Test
    void prefersRealAdaptersToVpnThatIsTheDefaultConnection() {
        assertEquals(List.of("192.168.1.5", "10.8.0.2", "172.17.0.1"), sorted("10.8.0.2",
                virtual("docker0", "172.17.0.1"), virtual("tun0", "10.8.0.2"), adapter("wlan0", "192.168.1.5")));
    }

    /** With a virtual switch of Hyper-V, even the address of the real network belongs to a virtual adapter. */
    @Test
    void prefersTheDefaultConnectionAmongVirtualAdapters() {
        assertEquals(List.of("192.168.1.5", "172.20.0.1"),
                sorted("192.168.1.5", virtual("WSL", "172.20.0.1"), virtual("External", "192.168.1.5")));
    }

    @Test
    void prefersPrivateAddresses() {
        assertEquals(List.of("192.168.1.5", "203.0.113.5"),
                sorted(null, adapter("eth0", "203.0.113.5"), adapter("eth1", "192.168.1.5")));
    }

    @Test
    void usesIpv6OnlyWithoutIpv4() {
        assertEquals(List.of("10.0.0.7", "fd00:0:0:0:0:0:0:5"), sorted(null,
                adapter("eth0", "fe80::5", "fd00::5", "fd00::6"), adapter("eth1", "fd00::7", "10.0.0.7")));
    }

    @Test
    void ignoresAddressesThatOthersCannotUse() {
        assertEquals(List.of(), sorted(null, adapter("eth0", "169.254.3.4", "fe80::5", "127.0.0.1", "::1")));
    }

    @ParameterizedTest
    @CsvSource({
            "eth0, eth0, false",
            "wlp3s0, wlp3s0, false",
            "br0, br0, false",
            "ethernet_32769, Intel(R) Ethernet Connection I219-V, false",
            "wireless_32768, Realtek RTL8822CE 802.11ac PCIe Adapter, false",
            "docker0, docker0, true",
            "br-1f2e3d, br-1f2e3d, true",
            "virbr0, virbr0, true",
            "wg0, wg0, true",
            "ethernet_32770, Hyper-V Virtual Ethernet Adapter, true",
            "ethernet_32771, VirtualBox Host-Only Ethernet Adapter, true",
            "ethernet_32772, TAP-Windows Adapter V9, true"})
    void recognizesVirtualAdapters(String name, String title, boolean virtual) {
        assertEquals(virtual, LocalNetwork.isVirtual(name, title));
    }

    /** The result depends on the computer, so this only checks what is true on all of them. */
    @Test
    void readsAdaptersOfThisComputer() throws Exception {
        for (Address address : LocalNetwork.find()) {
            assertFalse(address.ip().isLoopbackAddress());
            assertFalse(address.adapter().isEmpty());
        }
    }

    @Test
    void runningServerKeepsItsAddress(@TempDir Path directory) throws Exception {
        Path file = directory.resolve("server.properties");
        Files.writeString(file, "server-ip=127.0.0.1\nserver-port=25570\n");
        Eula.setAccepted(directory, true);
        ServerProcess process = new ServerProcess(Configuration.defaults());
        assertTrue(process.address().isEmpty());
        process.start(ServerProfile.create("Test", FakeServer.createJar(directory)));
        try {
            Files.writeString(file, "server-port=25580\n");
            assertEquals(List.of("127.0.0.1:25570"),
                    PlayerAddress.of(process.address().orElseThrow(), List.of()).stream()
                            .map(PlayerAddress::text)
                            .toList());
        } finally {
            process.kill();
            while (process.state().isActive()) {
                Thread.sleep(20);
            }
        }
        assertEquals(List.of("localhost:25580"), PlayerAddress.of(ServerAddress.of(directory), List.of()).stream()
                .map(PlayerAddress::text)
                .toList());
    }

}

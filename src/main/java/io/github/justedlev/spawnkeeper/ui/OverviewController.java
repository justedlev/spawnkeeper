package io.github.justedlev.spawnkeeper.ui;

import io.github.justedlev.spawnkeeper.files.AppLog;
import io.github.justedlev.spawnkeeper.server.LocalNetwork;
import io.github.justedlev.spawnkeeper.server.PlayerAddress;
import io.github.justedlev.spawnkeeper.server.ResourceUsage;
import io.github.justedlev.spawnkeeper.server.Server;
import io.github.justedlev.spawnkeeper.server.ServerAddress;
import io.github.justedlev.spawnkeeper.server.UsageHistory;
import io.github.palexdev.materialfx.controls.MFXButton;
import io.vavr.control.Try;
import javafx.fxml.FXML;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;

import java.net.SocketException;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.OptionalDouble;
import java.util.OptionalLong;

/** The dashboard: cards and charts with the players and resource usage of the selected server. */
public class OverviewController {

    private static final AppLog LOG = AppLog.of(OverviewController.class);
    private static final String UNKNOWN = "\u2013";
    private static final double MB = 1024 * 1024;
    private static final String INTERNET_GUIDE =
            "https://github.com/justedlev/spawnkeeper/blob/main/docs/user-guide.md#play-over-the-internet";
    /** The network can change at any time, for example when a VPN connects. */
    private static final long ADDRESS_INTERVAL = Duration.ofSeconds(5).toNanos();
    private static final long COPY_NOTE_TIME = Duration.ofSeconds(3).toNanos();

    /** What is needed to tell the address of a server, except what its process knows. */
    private record Addresses(Server server, ServerAddress inFile, List<LocalNetwork.Address> network, long foundAt) {
    }

    private final UiContext context;
    private final Texts texts;
    private final UsageTexts usageTexts;
    private final long interval;
    private String maxPlayers = "";
    /** The server in the charts, or null if they are not up to date. */
    private Server charted;
    private long chartedAt;
    /** Null until they are found, and while the dashboard is hidden. */
    private Addresses addresses;
    private boolean findingAddresses;
    /** The result of copying, shown for a short time, or null. */
    private String copyNote;
    private long copiedAt;

    @FXML private Label playersValue;
    @FXML private Label uptimeValue;
    @FXML private Label portValue;
    @FXML private ComboBox<PlayerAddress> address;
    @FXML private MFXButton copyAddressButton;
    @FXML private Label addressNote;
    @FXML private Label cpuValue;
    @FXML private Label memoryValue;
    @FXML private Label downloadValue;
    @FXML private Label uploadValue;
    @FXML private Label highestCpu;
    @FXML private Label highestMemory;
    @FXML private UsageChart playersChart;
    @FXML private UsageChart cpuChart;
    @FXML private UsageChart memoryChart;
    @FXML private UsageChart networkChart;
    @FXML private DetailsController detailsController;

    public OverviewController(UiContext context) {
        this.context = context;
        texts = context.texts();
        usageTexts = new UsageTexts(texts);
        interval = context.configuration().usageInterval().toNanos();
    }

    @FXML
    void initialize() {
        address.setConverter(new DisplayConverter<>(this::describe));
        address.getSelectionModel().selectedItemProperty().addListener((property, old, selected) -> {
            copyNote = null;
            showAddressNote();
        });
        copyAddressButton.disableProperty().bind(address.valueProperty().isNull());
        address.disableProperty().bind(address.valueProperty().isNull());
        playersChart.configure(texts, OverviewController::whole, OverviewController::whole, ChartLines::roundUp, 4,
                new UsageChart.Series("", point -> point.players().stream().asDoubleStream().findFirst()));
        cpuChart.configure(texts, share -> usageTexts.cpu(OptionalDouble.of(share)), share -> whole(share * 100) + "%",
                ChartLines::roundUp, 0.1, new UsageChart.Series("", point -> point.usage().cpu()));
        memoryChart.configure(texts, this::megabytes, this::megabytes, ChartLines::roundUpBytes, 64 * MB,
                new UsageChart.Series("", point -> point.usage().memory().stream().asDoubleStream().findFirst()));
        networkChart.configure(texts, this::speed, this::speed, ChartLines::roundUpBytes, 16 * 1024,
                new UsageChart.Series("\u2193 ", point -> point.usage().computerDownload()),
                new UsageChart.Series("\u2191 ", point -> point.usage().computerUpload()));
    }

    /** Uses the values of {@code server.properties}, or their defaults. */
    void showProperties(Map<String, String> properties) {
        maxPlayers = properties.getOrDefault("max-players", "20");
    }

    @FXML
    void copyAddress() {
        ClipboardContent content = new ClipboardContent();
        content.putString(address.getValue().text());
        boolean copied = Clipboard.getSystemClipboard().setContent(content);
        copyNote = texts.get(copied ? "overview.address.copied" : "overview.address.failed");
        copiedAt = System.nanoTime();
        showAddressNote();
    }

    @FXML
    void openInternetGuide() {
        context.openDocument().accept(INTERNET_GUIDE);
    }

    /**
     * @param server  the selected server, or null if there is none
     * @param visible whether the dashboard is shown, because drawing hidden charts would be wasted work
     */
    void refresh(Server server, boolean visible) {
        detailsController.refresh(server, visible);
        if (server == null || !visible) {
            charted = null;
            addresses = null;
        }
        if (server == null) {
            return;
        }
        boolean active = server.process().state().isActive();
        playersValue.setText(active ? server.process().players().size() + " / " + maxPlayers : UNKNOWN);
        Duration uptime = server.process().uptime();
        uptimeValue.setText(active ? String.format("%d:%02d:%02d",
                uptime.toHours(), uptime.toMinutesPart(), uptime.toSecondsPart()) : UNKNOWN);
        ResourceUsage used = active ? server.usage().latest() : ResourceUsage.UNKNOWN;
        cpuValue.setText(usageTexts.cpu(used.cpu()));
        memoryValue.setText(usageTexts.memory(used.memory(), server.profile().maxRamMb()));
        downloadValue.setText(usageTexts.speed(used.computerDownload()));
        uploadValue.setText(usageTexts.speed(used.computerUpload()));
        long now = System.nanoTime();
        if (visible) {
            findAddresses(server, now);
            showAddresses(server);
        }
        if (visible && (server != charted || now - chartedAt >= interval)) {
            charted = server;
            chartedAt = now;
            showCharts(server, now);
        }
    }

    /** Looks for the address outside the JavaFX thread, because the system can take long to list its adapters. */
    private void findAddresses(Server server, long now) {
        if (findingAddresses || addresses != null && addresses.server() == server
                && now - addresses.foundAt() < ADDRESS_INTERVAL) {
            return;
        }
        findingAddresses = true;
        context.background().run(() -> new Addresses(server, ServerAddress.of(server.profile().directoryPath()),
                // Without a list of adapters, players on this computer can still join.
                Try.of(LocalNetwork::find)
                        .recover(SocketException.class, e -> List.of())
                        .get(),
                System.nanoTime()),
                found -> {
                    findingAddresses = false;
                    addresses = found;
                }, error -> {
                    findingAddresses = false;
                    LOG.error(error);
                });
    }

    private void showAddresses(Server server) {
        if (addresses == null || addresses.server() != server) {
            addresses = null;
            portValue.setText(UNKNOWN);
            address.getItems().clear();
            address.setValue(null);
        } else {
            // The file may have changed since the server started.
            ServerAddress current = server.process().address().orElse(addresses.inFile());
            portValue.setText(String.valueOf(current.port()));
            List<PlayerAddress> found = PlayerAddress.of(current, addresses.network());
            if (!found.equals(address.getItems())) {
                offer(found);
            }
        }
        showAddressNote();
    }

    /** Keeps an address that the user chose instead of the first one, as long as it exists. */
    private void offer(List<PlayerAddress> found) {
        PlayerAddress previous = address.getSelectionModel().getSelectedIndex() > 0 ? address.getValue() : null;
        address.getItems().setAll(found);
        address.setValue(found.stream()
                .filter(item -> previous != null && item.host().equals(previous.host()))
                .findFirst()
                .or(() -> found.stream().findFirst())
                .orElse(null));
    }

    private void showAddressNote() {
        if (copyNote != null && System.nanoTime() - copiedAt >= COPY_NOTE_TIME) {
            copyNote = null;
        }
        PlayerAddress selected = address.getValue();
        if (copyNote != null) {
            addressNote.setText(copyNote);
        } else if (selected != null) {
            addressNote.setText(texts.get("overview.address.note." + selected.kind()));
        } else {
            addressNote.setText(addresses == null ? "" : texts.get("overview.address.note.none"));
        }
    }

    private String describe(PlayerAddress item) {
        return switch (item.kind()) {
            case NETWORK -> texts.get("overview.address.network", item.text(), item.adapter());
            case COMPUTER -> texts.get("overview.address.computer", item.text());
            case SERVER_IP -> item.text();
        };
    }

    private void showCharts(Server server, long now) {
        UsageHistory history = server.usage();
        List<UsageHistory.Point> points = history.points();
        playersChart.show(points, now, OptionalDouble.empty());
        cpuChart.show(points, now, OptionalDouble.empty());
        memoryChart.show(points, now, OptionalDouble.of(server.profile().maxRamMb() * MB));
        networkChart.show(points, now, OptionalDouble.empty());
        highestCpu.setText(texts.get("chart.highest", usageTexts.cpu(history.highestCpu())));
        OptionalLong memory = history.highestMemory();
        highestMemory.setText(texts.get("chart.highest",
                memory.isEmpty() ? UNKNOWN : megabytes(memory.getAsLong())));
    }

    private String megabytes(double bytes) {
        return texts.get("unit.mb", whole(bytes / MB));
    }

    private String speed(double bytesPerSecond) {
        return usageTexts.speed(OptionalDouble.of(bytesPerSecond));
    }

    private static String whole(double value) {
        return String.valueOf(Math.round(value));
    }

}

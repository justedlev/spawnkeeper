package io.github.justedlev.spawnkeeper.model;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;
import com.fasterxml.jackson.databind.JsonNode;
import io.vavr.control.Try;

import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.Collections;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.StreamSupport;

/**
 * When a server is backed up automatically: at an interval, or at a set time on every day or on some days of the week.
 *
 * @param intervalHours hours between two backups, or 0 if there is no interval
 * @param time          the local time of the backups, or null if they are not made at a set time
 * @param days          the days for {@code time}, or null for every day
 * @param keep          how many automatic backups to keep
 * @param since         when the user chose {@code time}, so that earlier times do not count as missed. Null if unknown
 */
public record BackupSchedule(int intervalHours, LocalTime time, Set<DayOfWeek> days, int keep, Instant since) {

    public enum Mode {
        OFF, INTERVAL, DAILY, WEEKLY
    }

    public static final LocalTime DEFAULT_TIME = LocalTime.of(4, 0);
    public static final Set<DayOfWeek> DEFAULT_DAYS = Set.of(DayOfWeek.MONDAY);
    private static final int DEFAULT_KEEP = 10;
    public static final BackupSchedule OFF = new BackupSchedule(0, DEFAULT_KEEP);

    public BackupSchedule {
        intervalHours = time == null ? Math.max(0, intervalHours) : 0;
        if (time == null) {
            days = null;
            since = null;
        } else {
            time = time.truncatedTo(ChronoUnit.MINUTES);
            if (days != null) {
                // Every day instead of no day would replace the old backups faster than the user wanted.
                days = Collections.unmodifiableSet(EnumSet.copyOf(days.isEmpty() ? DEFAULT_DAYS : days));
            }
        }
        // A missing or damaged number must not delete more backups than the default does.
        keep = keep < 1 ? DEFAULT_KEEP : keep;
    }

    /** Backups at an interval, or none if it is 0. */
    public BackupSchedule(int intervalHours, int keep) {
        this(intervalHours, null, null, keep, null);
    }

    public static BackupSchedule daily(LocalTime time, int keep, Instant since) {
        return new BackupSchedule(0, time, null, keep, since);
    }

    public static BackupSchedule weekly(Set<DayOfWeek> days, LocalTime time, int keep, Instant since) {
        return new BackupSchedule(0, time, days, keep, since);
    }

    /**
     * Reads saved settings. A damaged value is replaced, because the application does not start if this fails. A set
     * time stays a set time, so that damage does not silently turn the backups off.
     */
    @JsonCreator(mode = JsonCreator.Mode.DELEGATING)
    static BackupSchedule fromJson(JsonNode json) {
        LocalTime time = json.hasNonNull("time")
                ? Try.of(() -> LocalTime.parse(json.get("time").asText()))
                        .getOrElse(DEFAULT_TIME)
                : null;
        Set<DayOfWeek> days = json.hasNonNull("days")
                ? StreamSupport.stream(json.get("days").spliterator(), false)
                        .flatMap(day -> Try.of(() -> DayOfWeek.valueOf(day.asText())).toJavaStream())
                        .collect(Collectors.toSet())
                : null;
        Instant since = Try.of(() -> Instant.parse(json.path("since").asText()))
                .filter(instant -> instant.isAfter(Instant.EPOCH))
                .getOrNull();
        return new BackupSchedule(number(json.path("intervalHours")), time, days, number(json.path("keep")), since);
    }

    /** Returns 0 if this is not a number. A number that is too large must not turn into a small one. */
    private static int number(JsonNode json) {
        return Try.of(() -> new BigDecimal(json.asText().strip()))
                .map(value -> value.max(BigDecimal.ZERO).min(BigDecimal.valueOf(Integer.MAX_VALUE)).intValue())
                .getOrElse(0);
    }

    @JsonValue
    Map<String, Object> toJson() {
        Map<String, Object> json = new LinkedHashMap<>();
        json.put("intervalHours", intervalHours);
        json.put("keep", keep);
        if (time != null) {
            json.put("time", time.toString());
        }
        if (days != null) {
            json.put("days", days);
        }
        if (since != null) {
            json.put("since", since.toString());
        }
        return json;
    }

    public BackupSchedule withKeep(int keep) {
        return new BackupSchedule(intervalHours, time, days, keep, since);
    }

    public Mode mode() {
        if (time != null) {
            return days == null ? Mode.DAILY : Mode.WEEKLY;
        }
        return intervalHours > 0 ? Mode.INTERVAL : Mode.OFF;
    }

    public boolean enabled() {
        return mode() != Mode.OFF;
    }

    /**
     * Returns the first planned time after another one. Only for a schedule that is enabled.
     *
     * <p>Each day has exactly one planned time, also when the clocks change: a time that is skipped moves forward by
     * the length of the gap, and of a time that comes twice, only the first one counts.
     */
    public Instant nextAfter(Instant previous, ZoneId zone) {
        if (time == null) {
            return previous.plus(Duration.ofHours(intervalHours));
        }
        // The day before, because a skipped time can move past midnight.
        LocalDate start = previous.atZone(zone).toLocalDate().minusDays(1);
        // One day more than a week, for a time that has just passed on the only chosen day.
        return IntStream.rangeClosed(0, 9)
                .mapToObj(start::plusDays)
                .filter(date -> days == null || days.contains(date.getDayOfWeek()))
                .map(date -> date.atTime(time).atZone(zone).toInstant())
                .filter(planned -> planned.isAfter(previous))
                .findFirst()
                .orElseThrow();
    }

}

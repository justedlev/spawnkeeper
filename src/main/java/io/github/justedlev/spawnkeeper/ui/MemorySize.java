package io.github.justedlev.spawnkeeper.ui;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Locale;
import java.util.OptionalInt;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Writes memory limits in readable units without rounding them, and reads what users type. */
final class MemorySize {

    private static final int MB_PER_GB = 1024;
    private static final Pattern TYPED = Pattern.compile("(\\d{1,9}(?:[.,]\\d{1,9})?)\\s*(\\D*)");
    private static final BigDecimal LARGEST = BigDecimal.valueOf(Integer.MAX_VALUE);

    private final Texts texts;
    private final Locale locale;

    MemorySize(Texts texts) {
        this.texts = texts;
        locale = Locale.forLanguageTag(texts.language());
    }

    /** Uses gigabytes only for whole and half ones, so {@link #parse} returns the same number. */
    String format(int megabytes) {
        if (megabytes < MB_PER_GB || megabytes % (MB_PER_GB / 2) != 0) {
            return texts.get("unit.mb", megabytes);
        }
        double gigabytes = (double) megabytes / MB_PER_GB;
        return texts.get("unit.gb", String.format(locale, megabytes % MB_PER_GB == 0 ? "%.0f" : "%.1f", gigabytes));
    }

    /**
     * Returns megabytes, or empty if the text is not a size. A number without a unit is in megabytes. The English units
     * work in every language. Gigabytes are rounded to whole megabytes, because 1.3 GB is not a whole number of them.
     */
    OptionalInt parse(String text) {
        Matcher matcher = TYPED.matcher(text.strip());
        if (!matcher.matches()) {
            return OptionalInt.empty();
        }
        BigDecimal number = new BigDecimal(matcher.group(1).replace(',', '.'));
        String unit = matcher.group(2);
        BigDecimal megabytes;
        if (isUnit(unit, "unit.gb", "GB")) {
            megabytes = number.multiply(BigDecimal.valueOf(MB_PER_GB)).setScale(0, RoundingMode.HALF_UP);
        } else if (unit.isEmpty() || isUnit(unit, "unit.mb", "MB")) {
            megabytes = number.stripTrailingZeros();
        } else {
            return OptionalInt.empty();
        }
        return megabytes.scale() > 0 || megabytes.compareTo(LARGEST) > 0 ? OptionalInt.empty()
                : OptionalInt.of(megabytes.intValueExact());
    }

    private boolean isUnit(String unit, String key, String english) {
        return unit.equalsIgnoreCase(texts.get(key, "").strip()) || unit.equalsIgnoreCase(english);
    }

}

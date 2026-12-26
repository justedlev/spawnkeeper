package io.github.justedlev.spawnkeeper.ui;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.OptionalInt;

import static org.junit.jupiter.api.Assertions.*;

class MemorySizeTest {

    private final MemorySize english = new MemorySize(new Texts("en"));
    private final MemorySize russian = new MemorySize(new Texts("ru"));

    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            512   | 512 MB  | 512 МБ
            2048  | 2 GB    | 2 ГБ
            2560  | 2.5 GB  | 2,5 ГБ
            3000  | 3000 MB | 3000 МБ
            10240 | 10 GB   | 10 ГБ
            """)
    void formatsReadableUnits(int megabytes, String inEnglish, String inRussian) {
        assertEquals(inEnglish, english.format(megabytes));
        assertEquals(inRussian, russian.format(megabytes));
    }

    /** Otherwise showing a server would change its limits. */
    @Test
    void readsWhatItWrites() {
        for (int megabytes = 0; megabytes < 20_000; megabytes++) {
            assertEquals(OptionalInt.of(megabytes), english.parse(english.format(megabytes)));
            assertEquals(OptionalInt.of(megabytes), russian.parse(russian.format(megabytes)));
        }
        assertEquals(OptionalInt.of(Integer.MAX_VALUE - 511), english.parse(english.format(Integer.MAX_VALUE - 511)));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            6144      | 6144
            3000MB    | 3000
            1,5 gb    | 1536
            1.3 GB    | 1331
            2048.0 mb | 2048
            """)
    void readsExactValues(String text, int megabytes) {
        assertEquals(OptionalInt.of(megabytes), english.parse(" " + text + " "));
        assertEquals(OptionalInt.of(megabytes), russian.parse(text));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "GB", "-1024", "abc", "1.5", "2 TB", "1 2 GB", "999999999 GB", "99999999999"})
    void rejectsOtherTexts(String text) {
        assertEquals(OptionalInt.empty(), english.parse(text));
    }

}

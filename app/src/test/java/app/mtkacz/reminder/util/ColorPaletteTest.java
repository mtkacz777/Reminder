package app.mtkacz.reminder.util;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import android.graphics.Color;

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.FieldSource;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import app.mtkacz.reminder.R;

class ColorPaletteTest {

    @Nested
    class PaletteIntegrityTests {

        @Test
        void taskColorsPalette_has30UniqueOpaqueColorsMatchingNameResources() {
            int[] values = ColorPalette.getTaskColorValues();
            int[] nameRes = ColorPalette.getTaskColorNameResIds();

            Set<Integer> uniqueColors = new HashSet<>();
            for (int color : values) {
                uniqueColors.add(color);
            }

            assertAll(
                    () -> assertEquals(30, values.length),
                    () -> assertEquals(values.length, nameRes.length),
                    () -> assertEquals(values.length, uniqueColors.size()),
                    () -> {
                        for (int color : values) {
                            assertEquals(0xFF000000, color & 0xFF000000, "Color must be opaque: " + ColorPalette.toHex(color));
                        }
                    },
                    () -> {
                        for (int resId : nameRes) {
                            assertNotEquals(0, resId);
                        }
                    }
            );
        }

        @Test
        void appAccentPalette_has30UniqueOpaqueColorsMatchingNameResources() {
            int[] values = ColorPalette.getAppAccentValues();
            int[] nameRes = ColorPalette.getAppAccentNameResIds();

            Set<Integer> uniqueColors = new HashSet<>();
            for (int color : values) {
                uniqueColors.add(color);
            }

            assertAll(
                    () -> assertEquals(30, values.length),
                    () -> assertEquals(values.length, nameRes.length),
                    () -> assertEquals(values.length, uniqueColors.size()),
                    () -> {
                        for (int color : values) {
                            assertEquals(0xFF000000, color & 0xFF000000, "Color must be opaque: " + ColorPalette.toHex(color));
                        }
                    },
                    () -> {
                        for (int resId : nameRes) {
                            assertNotEquals(0, resId);
                        }
                    }
            );
        }
    }

    @Nested
    class ColorNameAndHexFormattingTests {

        static final List<Arguments> hexCases = List.of(
                Arguments.of(0xFF000000, "#000000"),
                Arguments.of(0xFFFFFFFF, "#FFFFFF"),
                Arguments.of(0xFF1E88E5, "#1E88E5"),
                Arguments.of(0x001E88E5, "#1E88E5"),
                Arguments.of(0x800A0B0C, "#0A0B0C"),
                Arguments.of(0x00000000, "#000000")
        );

        @ParameterizedTest
        @FieldSource("hexCases")
        void toHex_stripsAlphaAndFormatsUppercaseSixDigitHex(int colorInt, String expectedHex) {
            assertEquals(expectedHex, ColorPalette.toHex(colorInt));
        }

        @Test
        void findTaskColorNameRes_resolvesDefaultPaletteAndCustomColors() {
            int[] values = ColorPalette.getTaskColorValues();
            int[] nameRes = ColorPalette.getTaskColorNameResIds();

            assertAll(
                    () -> assertEquals(R.string.color_default, ColorPalette.findTaskColorNameRes(0)),
                    () -> assertEquals(nameRes[0], ColorPalette.findTaskColorNameRes(values[0])),
                    () -> assertEquals(nameRes[values.length - 1], ColorPalette.findTaskColorNameRes(values[values.length - 1])),
                    () -> assertEquals(0, ColorPalette.findTaskColorNameRes(0xFF123456))
            );
        }

        @Test
        void findAppAccentColorNameRes_resolvesDefaultGreyPaletteAndCustomColors() {
            int[] values = ColorPalette.getAppAccentValues();
            int[] nameRes = ColorPalette.getAppAccentNameResIds();

            assertAll(
                    () -> assertEquals(R.string.color_grey_default, ColorPalette.findAppAccentColorNameRes(Color.GRAY)),
                    () -> assertEquals(nameRes[0], ColorPalette.findAppAccentColorNameRes(values[0])),
                    () -> assertEquals(nameRes[values.length - 1], ColorPalette.findAppAccentColorNameRes(values[values.length - 1])),
                    () -> assertEquals(0, ColorPalette.findAppAccentColorNameRes(0xFF654321)),
                    () -> assertTrue(ColorPalette.findAppAccentColorNameRes(0xFF000000) != 0)
            );
        }
    }
}

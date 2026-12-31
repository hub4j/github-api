package org.kohsuke.github.internal;

import org.junit.Test;

import java.util.Locale;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.*;
import static org.junit.Assert.assertThrows;

// TODO: Auto-generated Javadoc
/**
 * The Class EnumUtilsTest.
 */
public class EnumUtilsTest {

    /**
     * Create default EnumUtilsTest instance
     */
    public EnumUtilsTest() {
    }

    /**
     * Turkish has its own upper and lower case forms of "i". They must not reach enum names.
     */
    @Test
    public void testDefaultLocaleDoesNotAffectConversion() {
        Locale original = Locale.getDefault();
        try {
            Locale.setDefault(new Locale("tr", "TR"));

            assertThat(EnumUtils.toLowerCaseName(TestEnum.IN_PROGRESS), equalTo("in_progress"));
            assertThat(EnumUtils.parseEnum(TestEnum.class, "in_progress"), equalTo(TestEnum.IN_PROGRESS));
            assertThat(EnumUtils.getEnumOrDefault(TestEnum.class, "in_progress", TestEnum.UNKNOWN),
                    equalTo(TestEnum.IN_PROGRESS));
        } finally {
            Locale.setDefault(original);
        }
    }

    /**
     * Test get enum.
     */
    @Test
    public void testGetEnum() {
        assertThat(EnumUtils.getEnumOrDefault(TestEnum.class, null, TestEnum.UNKNOWN), equalTo(TestEnum.UNKNOWN));

        assertThat(EnumUtils.getNullableEnumOrDefault(TestEnum.class, null, TestEnum.UNKNOWN), nullValue());
        assertThat(EnumUtils.getNullableEnumOrDefault(TestEnum.class, "foobar", TestEnum.UNKNOWN),
                equalTo(TestEnum.UNKNOWN));
        assertThat(EnumUtils.getNullableEnumOrDefault(TestEnum.class, "VALUE_1", TestEnum.UNKNOWN),
                equalTo(TestEnum.VALUE_1));
        assertThat(EnumUtils.getNullableEnumOrDefault(TestEnum.class, "value_1", TestEnum.UNKNOWN),
                equalTo(TestEnum.VALUE_1));
        assertThat(EnumUtils.getNullableEnumOrDefault(TestEnum.class, "VALUE_2", TestEnum.UNKNOWN),
                equalTo(TestEnum.VALUE_2));
        assertThat(EnumUtils.getNullableEnumOrDefault(TestEnum.class, "vAlUe_2", TestEnum.UNKNOWN),
                equalTo(TestEnum.VALUE_2));
    }

    /**
     * Without a default, an unknown value is an error.
     */
    @Test
    public void testParseEnumRejectsUnknownValue() {
        assertThrows(IllegalArgumentException.class, () -> EnumUtils.parseEnum(TestEnum.class, "foobar"));
    }

    private enum TestEnum {
        IN_PROGRESS, VALUE_1, VALUE_2, UNKNOWN;
    }
}

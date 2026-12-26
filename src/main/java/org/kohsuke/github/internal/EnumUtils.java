package org.kohsuke.github.internal;

import java.util.Locale;
import java.util.logging.Logger;

/**
 * Utils for Enums.
 */
public final class EnumUtils {

    private static final Logger LOGGER = Logger.getLogger(EnumUtils.class.getName());

    /**
     * Returns an enum value matching the value if found, {@code defaultEnum} if the value is null or cannot be matched
     * to a value of the enum.
     *
     * @param <E>
     *            the type of the enum
     * @param enumClass
     *            the type of the enum
     * @param value
     *            the value to interpret
     * @param defaultEnum
     *            the default enum value if the value doesn't match one of the enum value
     * @return an enum value
     */
    public static <E extends Enum<E>> E getEnumOrDefault(Class<E> enumClass, String value, E defaultEnum) {
        try {
            if (value != null) {
                return parseEnum(enumClass, value);
            }
        } catch (IllegalArgumentException e) {
        }

        LOGGER.warning("Unknown value " + value + " for enum class " + enumClass.getName() + ", defaulting to "
                + defaultEnum.name());
        return defaultEnum;
    }

    /**
     * Returns an enum value matching the value if found, null if the value is null and {@code defaultEnum} if the value
     * cannot be matched to a value of the enum.
     * <p>
     * The value is converted to uppercase before being matched to the enum values.
     *
     * @param <E>
     *            the type of the enum
     * @param enumClass
     *            the type of the enum
     * @param value
     *            the value to interpret
     * @param defaultEnum
     *            the default enum value if the value doesn't match one of the enum value
     * @return an enum value or null
     */
    public static <E extends Enum<E>> E getNullableEnumOrDefault(Class<E> enumClass, String value, E defaultEnum) {
        if (value == null) {
            return null;
        }
        return getEnumOrDefault(enumClass, value, defaultEnum);
    }

    /**
     * Returns the enum value matching the value.
     * <p>
     * The value is converted to uppercase before being matched to the enum values. The default locale does not affect
     * the result.
     *
     * @param <E>
     *            the type of the enum
     * @param enumClass
     *            the type of the enum
     * @param value
     *            the value to interpret
     * @return an enum value
     * @throws IllegalArgumentException
     *             if the value cannot be matched to a value of the enum
     */
    public static <E extends Enum<E>> E parseEnum(Class<E> enumClass, String value) {
        return Enum.valueOf(enumClass, value.toUpperCase(Locale.ROOT));
    }

    /**
     * Returns the name of the enum value in lowercase, which is the form GitHub uses. Underscores stay as they are.
     * <p>
     * The default locale does not affect the result.
     *
     * @param value
     *            the enum value
     * @return the name in lowercase
     */
    public static String toLowerCaseName(Enum<?> value) {
        return value.name().toLowerCase(Locale.ROOT);
    }

    private EnumUtils() {
    }
}

package org.kohsuke.github.v2;

import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Logger;

import javax.annotation.CheckForNull;

/** Converts between enums and the texts that GitHub uses for them. */
final class EnumText {

    /** What was logged. It is static, because one unknown value is one message for the whole program. */
    private static final Set<String> LOGGED = ConcurrentHashMap.newKeySet();

    private static final Logger LOGGER = Logger.getLogger(EnumText.class.getName());

    /** How many messages to remember. New values are rare, so only a broken server gets here. */
    static final int LIMIT = 1000;

    private static void warnOnce(String message) {
        if (LOGGED.add(message)) {
            if (LOGGED.size() > LIMIT) {
                LOGGED.clear();
                LOGGED.add(message);
            }
            LOGGER.warning(message);
        }
    }

    /**
     * Finds the constant for a text, in any case. Logs each text without one a single time.
     *
     * @param text
     *            what GitHub sent, or null
     * @param unknown
     *            the constant for a text that this version does not know
     * @return the constant, or null if the text is null
     */
    @CheckForNull
    static <E extends Enum<E>> E parse(@CheckForNull String text, E unknown) {
        if (text == null) {
            return null;
        }
        Class<E> type = unknown.getDeclaringClass();
        try {
            return Enum.valueOf(type, text.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            warnOnce("This version does not know the value " + text + " of " + type.getName() + " and returns "
                    + unknown + " for it. It logs this once.");
            return unknown;
        }
    }

    /** Writes the name of a constant in lowercase, which is the form that GitHub uses. Underscores stay. */
    static String toLowerCaseName(Enum<?> value) {
        return value.name().toLowerCase(Locale.ROOT);
    }

    private EnumText() {
    }
}

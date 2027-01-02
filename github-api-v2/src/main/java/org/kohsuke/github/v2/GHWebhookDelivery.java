package org.kohsuke.github.v2;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Objects;

import javax.annotation.CheckForNull;
import javax.annotation.CheckReturnValue;
import javax.annotation.Nonnull;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * What a webhook received: the JSON, and the name of the event, which is not in the JSON.
 */
public abstract class GHWebhookDelivery extends GHReference {

    private static final String SIGNATURE_PREFIX = "sha256=";

    /**
     * Checks that a request comes from someone who knows the secret of the webhook. Do this before you parse the body.
     *
     * @param secret
     *            the secret of the webhook
     * @param signature
     *            the {@code X-Hub-Signature-256} header, or null if the request had none
     * @param body
     *            the body as it arrived. Decoding it can change the bytes.
     * @return true if the signature fits
     */
    public static boolean isSignatureValid(@Nonnull String secret, @CheckForNull String signature, byte[] body) {
        if (secret.isEmpty()) {
            throw new IllegalArgumentException("The secret is empty, so anyone could sign");
        }
        if (signature == null || !signature.startsWith(SIGNATURE_PREFIX)) {
            return false;
        }
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            String expected = SIGNATURE_PREFIX + HexFormat.of().formatHex(mac.doFinal(body));
            return MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8),
                    signature.getBytes(StandardCharsets.UTF_8));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Every Java has HmacSHA256", e);
        }
    }

    /**
     * Reads a payload. Its objects cannot send requests before you call {@link #bind(GitHub)}, because an app has to
     * read the id of the installation before it can create a client.
     *
     * @param eventName
     *            the {@code X-GitHub-Event} header
     * @param json
     *            the body
     * @return the payload, in the type for the event, or a plain {@link GHEventPayload} if the library does not know
     *         the event
     */
    @Nonnull
    public static GHEventPayload parse(@Nonnull String eventName, @Nonnull String json) {
        GHEventPayload payload = GitHub.offline().parse(json, GHEventPayload.typeOf(eventName));
        ((GHWebhookDelivery) payload).eventName = eventName;
        return payload;
    }

    private String eventName;

    private String json;

    GHWebhookDelivery(GitHub root, GHEndpoint endpoint) {
        super(root, endpoint);
    }

    /**
     * Binds this payload to a client. Sends no request.
     *
     * @param github
     *            the client
     * @return a payload with the same content, whose objects can send requests
     */
    @CheckReturnValue
    public abstract GHWebhookDelivery bind(GitHub github);

    /**
     * Gets the name of the event.
     *
     * @return the name, or null if you parsed a plain {@link GHEventPayload} without one
     */
    @CheckForNull
    public String getEventName() {
        return eventName;
    }

    /**
     * Gets what GitHub sent, including what the library does not know.
     *
     * @return the JSON
     */
    public String getJson() {
        return json;
    }

    /** Parses the JSON again, because the objects inside cannot change their client. */
    final <T extends GHWebhookDelivery> T bind(GitHub github, Class<T> type) {
        T bound = github.parse(Objects.requireNonNull(json, "Only a payload from parse can bind to a client"), type);
        ((GHWebhookDelivery) bound).eventName = eventName;
        return bound;
    }

    /** Keeps the JSON. Only {@link GitHub#parse} calls this, before anyone else has the payload. */
    final void keep(String source) {
        this.json = source;
    }
}

package com.example.fitnessapp.auth;

import net.openid.appauth.AuthorizationException;
import net.openid.appauth.TokenRequest;
import net.openid.appauth.TokenResponse;

import java.io.IOException;
import java.security.GeneralSecurityException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/** Called on background threads only. Serialize refresh-token rotation across UI and WorkManager. */
final class TokenExchange {
    private TokenExchange() {}

    static synchronized TokenResponse request(KeycloakClient client, SessionStore store, TokenRequest login)
            throws GeneralSecurityException, IOException, InterruptedException, AuthorizationException {
        String previous = login == null ? store.read() : null;
        if (login == null && previous == null) return null;
        CountDownLatch done = new CountDownLatch(1);
        TokenResponse[] result = new TokenResponse[1];
        AuthorizationException[] failure = new AuthorizationException[1];
        client.service.performTokenRequest(login == null ? client.refresh(previous) : login, (response, error) -> {
            result[0] = response;
            failure[0] = error;
            done.countDown();
        });
        if (!done.await(25, TimeUnit.SECONDS)) throw new InterruptedException("Token request timed out");
        if (failure[0] != null) throw failure[0];
        TokenResponse token = result[0];
        if (token == null || token.accessToken == null) throw new GeneralSecurityException("Missing access token");
        String next = token.refreshToken == null ? previous : token.refreshToken;
        if (next == null) throw new GeneralSecurityException("Missing refresh token");
        store.save(next);
        return token;
    }

    static synchronized String clear(SessionStore store) {
        try {
            return store.read();
        } catch (IOException | GeneralSecurityException | RuntimeException ignored) {
            return null;
        } finally {
            store.clear();
        }
    }
}

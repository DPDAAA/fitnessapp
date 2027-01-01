package com.example.fitnessapp.auth;

import android.content.Context;
import android.content.ContextWrapper;
import android.util.AtomicFile;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import net.openid.appauth.AuthorizationRequest;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;
import java.nio.charset.StandardCharsets;

import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class AccountTest {
    @Test public void loginUsesTheDevClientAndFreshPkceParameters() {
        AuthorizationRequest first = KeycloakClient.loginRequest();
        AuthorizationRequest next = KeycloakClient.loginRequest();
        assertEquals("fitness-android-dev", first.clientId);
        assertEquals("de.abtismus.fitness.dev:/oauth2redirect", first.redirectUri.toString());
        assertEquals("code", first.responseType);
        assertEquals("openid profile", first.scope);
        assertEquals("S256", first.codeVerifierChallengeMethod);
        assertNotNull(first.codeVerifier);
        assertNotNull(first.state);
        assertNotNull(first.nonce);
        assertNotEquals(first.state, next.state);
        assertNotEquals(first.nonce, next.nonce);
        assertNotEquals(first.codeVerifier, next.codeVerifier);
        assertFalse(first.toUri().toString().contains(first.codeVerifier));
    }

    @Test public void displayUsesOnlyThePreferredUsername() {
        assertEquals("Jörg", KeycloakClient.displayUsername(token("{\"preferred_username\":\"Jörg\"}")));
        assertNull(KeycloakClient.displayUsername(token("{\"sub\":\"internal-id\",\"email\":\"a@example.org\"}")));
        assertNull(KeycloakClient.displayUsername(token("{\"preferred_username\":\"  \"}")));
        assertNull(KeycloakClient.displayUsername("invalid"));
    }

    private String token(String claims) {
        return "header." + android.util.Base64.encodeToString(claims.getBytes(StandardCharsets.UTF_8),
                android.util.Base64.URL_SAFE | android.util.Base64.NO_WRAP | android.util.Base64.NO_PADDING)
                + ".signature";
    }

    @Test public void sessionSurvivesReopeningAndIsRemovedOnLogout() throws Exception {
        Context target = InstrumentationRegistry.getInstrumentation().getTargetContext();
        File dir = new File(target.getCacheDir(), "test-account");
        assertTrue(dir.isDirectory() || dir.mkdirs());
        Context isolated = new ContextWrapper(target) {
            @Override public File getNoBackupFilesDir() { return dir; }
        };
        SessionStore store = new SessionStore(isolated);
        try {
            store.clear();
            assertNull(store.read());
            String value = "example-test-refresh-token";
            store.save(value);
            byte[] data = new AtomicFile(new File(dir, "account.bin")).readFully();
            assertFalse(new String(data, StandardCharsets.UTF_8).contains(value));
            assertEquals(value, new SessionStore(isolated).read());
            store.save("replacement");
            assertEquals("replacement", store.read());
        } finally {
            store.clear();
        }
        assertNull(new SessionStore(isolated).read());
    }
}

package com.example.fitnessapp.auth;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.util.Base64;

import net.openid.appauth.AppAuthConfiguration;
import net.openid.appauth.AuthorizationRequest;
import net.openid.appauth.AuthorizationService;
import net.openid.appauth.AuthorizationServiceConfiguration;
import net.openid.appauth.GrantTypeValues;
import net.openid.appauth.ResponseTypeValues;
import net.openid.appauth.TokenRequest;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.Proxy;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

final class KeycloakClient {
    private static final String CLIENT = "fitness-android-dev";
    private static final String OIDC = "http://127.0.0.1:8180/realms/fitness/protocol/openid-connect/";
    private static final Uri TOKEN = Uri.parse(OIDC + "token");
    private static final Uri LOGOUT = Uri.parse(OIDC + "logout");
    private static final Uri ME = Uri.parse("http://127.0.0.1:8080/api/v1/me");
    private static final AuthorizationServiceConfiguration CONFIG =
            new AuthorizationServiceConfiguration(Uri.parse(OIDC + "auth"), TOKEN);

    final AuthorizationService service;

    KeycloakClient(Context context) {
        // Only the debug variant talks HTTP over the two local adb tunnels.
        service = new AuthorizationService(context, new AppAuthConfiguration.Builder()
                .setConnectionBuilder(KeycloakClient::open)
                .setSkipIssuerHttpsCheck(true)
                .build());
    }

    private static HttpURLConnection open(Uri endpoint) throws IOException {
        if (!TOKEN.equals(endpoint) && !ME.equals(endpoint) && !LOGOUT.equals(endpoint)) {
            throw new IOException("Unexpected endpoint");
        }
        HttpURLConnection connection = (HttpURLConnection) new URL(endpoint.toString()).openConnection(Proxy.NO_PROXY);
        connection.setInstanceFollowRedirects(false);
        connection.setConnectTimeout(6000);
        connection.setReadTimeout(10000);
        connection.setUseCaches(false);
        return connection;
    }

    static AuthorizationRequest loginRequest() {
        return new AuthorizationRequest.Builder(CONFIG, CLIENT,
                ResponseTypeValues.CODE, Uri.parse("de.abtismus.fitness.dev:/oauth2redirect"))
                .setScope("openid profile").setPrompt("login").build();
    }

    Intent login() {
        return service.getAuthorizationRequestIntent(loginRequest());
    }

    TokenRequest refresh(String token) {
        return new TokenRequest.Builder(CONFIG, CLIENT).setGrantType(GrantTypeValues.REFRESH_TOKEN)
                .setRefreshToken(token).build();
    }

    // Display only, after /me has verified this exact token. Never use a name for authorization.
    static String displayUsername(String accessToken) {
        String[] parts = accessToken.split("\\.", -1);
        if (parts.length != 3) return null;
        try {
            byte[] data = Base64.decode(parts[1], Base64.URL_SAFE | Base64.NO_WRAP);
            Object value = new JSONObject(new String(data, StandardCharsets.UTF_8)).opt("preferred_username");
            if (!(value instanceof String)) return null;
            String name = ((String) value).trim();
            return name.isEmpty() ? null : name;
        } catch (IllegalArgumentException | JSONException ignored) {
            return null;
        }
    }

    boolean verifyAccount(String accessToken) throws IOException, JSONException {
        HttpURLConnection connection = open(ME);
        try {
            connection.setRequestProperty("Authorization", "Bearer " + accessToken);
            int status = connection.getResponseCode();
            if (status == 401 || status == 403) return false;
            if (status != 200) throw new IOException("Profile unavailable");
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                    connection.getInputStream(), StandardCharsets.UTF_8))) {
                StringBuilder body = new StringBuilder();
                String line;
                while ((line = reader.readLine()) != null) body.append(line);
                UUID.fromString(new JSONObject(body.toString()).getString("id"));
                return true;
            }
        } finally {
            connection.disconnect();
        }
    }

    void logout(String refreshToken) throws IOException {
        HttpURLConnection connection = open(LOGOUT);
        try {
            connection.setRequestMethod("POST");
            connection.setDoOutput(true);
            connection.setRequestProperty("Content-Type", "application/x-www-form-urlencoded");
            String form = "client_id=" + CLIENT + "&refresh_token=" + Uri.encode(refreshToken);
            try (OutputStream out = connection.getOutputStream()) {
                out.write(form.getBytes(StandardCharsets.UTF_8));
            }
            connection.getResponseCode();
        } finally {
            connection.disconnect();
        }
    }
}

package com.example.fitnessapp.auth;

import android.app.Application;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;

import androidx.annotation.NonNull;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.MutableLiveData;

import com.example.fitnessapp.R;
import com.example.fitnessapp.storage.WorkoutProfiles;
import com.example.fitnessapp.ui.WorkoutQuery;

import net.openid.appauth.AuthorizationException;
import net.openid.appauth.AuthorizationResponse;
import net.openid.appauth.TokenRequest;
import net.openid.appauth.TokenResponse;

import org.json.JSONException;

import java.io.IOException;
import java.security.GeneralSecurityException;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class AccountViewModel extends AndroidViewModel {
    final MutableLiveData<Integer> status = new MutableLiveData<>(R.string.account_busy);
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final KeycloakClient client;
    private final SessionStore store;
    private boolean closed;
    private long expiresAt;
    private UUID verifiedId;
    String username;

    public AccountViewModel(@NonNull Application app) {
        super(app);
        store = new SessionStore(app);
        client = new KeycloakClient(app);
        restore();
    }

    void restore() {
        status.setValue(R.string.account_busy);
        exchange(null);
    }

    private void clearSession(int message) {
        WorkoutQuery.changeProfile(() -> {
            try {
                WorkoutProfiles.guest(getApplication());
                WorkoutSync.cancel(getApplication());
                String token = TokenExchange.clear(store);
                if (token != null && message == R.string.account_local && !worker.isShutdown()) {
                    worker.execute(() -> {
                        try {
                            client.logout(token);
                        } catch (IOException ignored) {
                            // Signing out locally must also work offline.
                        }
                    });
                }
                main.post(() -> {
                    username = null;
                    verifiedId = null;
                    status.setValue(message);
                });
            } catch (RuntimeException e) {
                status.postValue(R.string.account_profile_error);
            }
        });
    }

    Intent login() {
        status.setValue(R.string.account_browser);
        return client.login();
    }

    void result(Intent data) {
        AuthorizationResponse response = data == null ? null : AuthorizationResponse.fromIntent(data);
        if (response == null || response.authorizationCode == null) {
            AuthorizationException error = data == null ? null : AuthorizationException.fromIntent(data);
            status.setValue(error == null || error.code == AuthorizationException.GeneralErrors.USER_CANCELED_AUTH_FLOW.code
                    ? R.string.account_local : R.string.account_unavailable);
            return;
        }
        status.setValue(R.string.account_busy);
        exchange(response.createTokenExchangeRequest());
    }

    private void exchange(TokenRequest request) {
        worker.execute(() -> {
            TokenResponse response;
            int unavailable = request == null ? R.string.account_offline : R.string.account_unavailable;
            try {
                response = TokenExchange.request(client, store, request);
                if (response == null) {
                    clearSession(R.string.account_local);
                    return;
                }
            } catch (AuthorizationException e) {
                if ("invalid_grant".equals(e.error)) clearSession(R.string.account_expired);
                else status.postValue(unavailable);
                return;
            } catch (InterruptedException e) {
                status.postValue(unavailable);
                return;
            } catch (IOException | GeneralSecurityException | RuntimeException e) {
                clearSession(R.string.account_storage);
                return;
            }
            try {
                UUID id = client.verifyAccount(response.accessToken);
                if (id == null) {
                    clearSession(R.string.account_expired);
                    return;
                }
                String name = KeycloakClient.displayUsername(response.accessToken);
                main.post(() -> {
                    if (closed) return;
                    username = name;
                    verifiedId = id;
                    expiresAt = response.accessTokenExpirationTime == null ? 0 : response.accessTokenExpirationTime;
                    choose(WorkoutProfiles.Choice.CHECK);
                });
            } catch (IOException | JSONException | IllegalArgumentException e) {
                status.postValue(R.string.account_offline);
            }
        });
    }

    void choose(WorkoutProfiles.Choice choice) {
        UUID id = verifiedId;
        if (id == null) return;
        status.setValue(R.string.account_busy);
        WorkoutQuery.changeProfile(() -> {
            try {
                boolean entered = WorkoutProfiles.enter(getApplication(), id, choice);
                if (entered) WorkoutSync.schedule(getApplication());
                status.postValue(entered ? R.string.account_connected : R.string.account_choice);
            } catch (RuntimeException e) {
                status.postValue(R.string.account_profile_error);
            }
        });
    }

    void refreshIfNeeded() {
        if (status.getValue() == R.string.account_connected && System.currentTimeMillis() >= expiresAt) restore();
    }

    void logout() {
        status.setValue(R.string.account_busy);
        clearSession(R.string.account_local);
    }

    @Override protected void onCleared() {
        closed = true;
        client.service.dispose();
        worker.shutdown();
    }
}

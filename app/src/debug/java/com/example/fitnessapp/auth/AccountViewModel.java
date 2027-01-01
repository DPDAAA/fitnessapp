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
        worker.execute(() -> {
            try {
                String token = store.read();
                main.post(() -> {
                    if (closed) return;
                    if (token == null) clearSession(R.string.account_local);
                    else exchange(client.refresh(token), token);
                });
            } catch (IOException | GeneralSecurityException | RuntimeException e) {
                clearSession(R.string.account_storage);
            }
        });
    }

    private void clearSession(int message) {
        WorkoutQuery.changeProfile(() -> {
            try {
                WorkoutProfiles.guest(getApplication());
                store.clear();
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
        exchange(response.createTokenExchangeRequest(), null);
    }

    private void exchange(TokenRequest request, String previous) {
        client.service.performTokenRequest(request, (response, error) -> {
            if (closed) return;
            if (response == null || response.accessToken == null) {
                if (error != null && "invalid_grant".equals(error.error)) {
                    worker.execute(() -> clearSession(R.string.account_expired));
                } else {
                    status.setValue(previous == null ? R.string.account_unavailable : R.string.account_offline);
                }
                return;
            }
            String refresh = response.refreshToken == null ? previous : response.refreshToken;
            if (refresh == null) {
                status.setValue(R.string.account_unavailable);
                return;
            }
            worker.execute(() -> {
                try {
                    store.save(refresh);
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
        });
    }

    void choose(WorkoutProfiles.Choice choice) {
        UUID id = verifiedId;
        if (id == null) return;
        status.setValue(R.string.account_busy);
        WorkoutQuery.changeProfile(() -> {
            try {
                boolean entered = WorkoutProfiles.enter(getApplication(), id, choice);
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
        worker.execute(() -> {
            String token = null;
            try {
                token = store.read();
            } catch (IOException | GeneralSecurityException | RuntimeException ignored) {
                // Local sign-out must work with a damaged session too.
            }
            clearSession(R.string.account_local);
            if (token != null) {
                try {
                    client.logout(token);
                } catch (IOException ignored) {
                    // Local sign-out also works offline.
                }
            }
        });
    }

    @Override protected void onCleared() {
        closed = true;
        client.service.dispose();
        worker.shutdown();
    }
}

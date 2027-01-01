package com.example.fitnessapp.auth;

import com.example.fitnessapp.storage.WorkoutExchange;
import com.example.fitnessapp.storage.WorkoutExchange.Upload;
import com.example.fitnessapp.storage.WorkoutSyncRepository.Change;
import com.example.fitnessapp.storage.WorkoutSyncRepository.Operation;

import org.json.JSONArray;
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

final class WorkoutApi implements WorkoutExchange.Api {
    private static final String BASE = "http://127.0.0.1:8080/api/v1/workouts";
    private final String token;

    WorkoutApi(String token) {
        this.token = token;
    }

    private HttpURLConnection open(String path) throws IOException {
        HttpURLConnection http = (HttpURLConnection) new URL(BASE + path).openConnection(Proxy.NO_PROXY);
        http.setInstanceFollowRedirects(false);
        http.setUseCaches(false);
        http.setConnectTimeout(6000);
        http.setReadTimeout(10000);
        http.setRequestProperty("Authorization", "Bearer " + token);
        return http;
    }

    private static String body(HttpURLConnection http) throws IOException {
        try (BufferedReader in = new BufferedReader(new InputStreamReader(http.getInputStream(), StandardCharsets.UTF_8))) {
            StringBuilder result = new StringBuilder();
            String line;
            while ((line = in.readLine()) != null) result.append(line);
            return result.toString();
        }
    }

    @Override public JSONArray list(int offset) throws IOException, JSONException {
        HttpURLConnection http = open("?limit=100&offset=" + offset);
        try {
            if (http.getResponseCode() != 200) throw new IOException("List unavailable");
            return new JSONArray(body(http));
        } finally {
            http.disconnect();
        }
    }

    @Override public JSONObject get(UUID id) throws IOException, JSONException {
        HttpURLConnection http = open("/" + id);
        try {
            int code = http.getResponseCode();
            if (code == 404) return null;
            if (code != 200) throw new IOException("Workout unavailable");
            return new JSONObject(body(http));
        } finally {
            http.disconnect();
        }
    }

    @Override public Upload send(Change change, JSONObject payload) throws IOException, JSONException {
        boolean create = change.operation == Operation.CREATE;
        boolean delete = change.operation == Operation.DELETE;
        HttpURLConnection http = open(create ? "" : "/" + change.workoutId + "?version=" + change.serverVersion);
        try {
            http.setRequestMethod(delete ? "DELETE" : create ? "POST" : "PUT");
            if (!delete) {
                http.setDoOutput(true);
                http.setRequestProperty("Content-Type", "application/json");
                try (OutputStream out = http.getOutputStream()) {
                    out.write(payload.toString().getBytes(StandardCharsets.UTF_8));
                }
            }
            int code = http.getResponseCode();
            if (delete && (code == 204 || code == 404)) return Upload.ACCEPTED;
            if (code == 400 || code == 413) return Upload.INVALID;
            if (code == 409 || (code == 404 && !create)) return Upload.CONFLICT;
            if (delete || (code != 200 && !(create && code == 201))) throw new IOException("Upload unavailable");
            JSONObject result = new JSONObject(body(http));
            if (result.getLong("version") != change.serverVersion + 1
                    || !change.workoutId.toString().equals(result.getJSONObject("workout").getString("id"))) {
                throw new IOException("Unexpected upload response");
            }
            return Upload.ACCEPTED;
        } finally {
            http.disconnect();
        }
    }
}

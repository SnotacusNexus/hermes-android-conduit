package app.hermesconduit.vehicle;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.CookieHandler;
import java.net.CookieManager;
import java.net.CookiePolicy;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

/** Minimal HTTP client for the conduit_push device channel (cookie login + long-poll). */
final class DeviceClient {
    static {
        CookieHandler.setDefault(new CookieManager(null, CookiePolicy.ACCEPT_ALL));
    }

    private final String base;

    DeviceClient(String base) {
        String b = base == null ? "" : base.trim();
        while (b.endsWith("/")) b = b.substring(0, b.length() - 1);
        this.base = b;
    }

    private HttpURLConnection open(String path, int readTimeoutMs) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(base + path).openConnection();
        c.setConnectTimeout(10000);
        c.setReadTimeout(readTimeoutMs);
        c.setUseCaches(false);
        c.setRequestProperty("Accept", "application/json");
        return c;
    }

    private static String readAll(HttpURLConnection c) throws IOException {
        InputStream in = c.getInputStream();
        if (in == null) return "";
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        int n;
        while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
        in.close();
        return new String(bos.toByteArray(), StandardCharsets.UTF_8);
    }

    private static void drain(HttpURLConnection c) {
        try {
            InputStream in = c.getErrorStream();
            if (in == null) in = c.getInputStream();
            if (in != null) {
                byte[] buf = new byte[1024];
                while (in.read(buf) > 0) { /* discard */ }
                in.close();
            }
        } catch (Exception ignored) {
        }
    }

    /** POST /auth/password-login, storing the session cookie in the default CookieManager. */
    int login(String username, String password) throws IOException {
        HttpURLConnection c = open("/auth/password-login", 15000);
        c.setRequestMethod("POST");
        c.setDoOutput(true);
        c.setRequestProperty("Content-Type", "application/json");
        JSONObject body = new JSONObject();
        try {
            body.put("provider", "basic");
            body.put("username", username);
            body.put("password", password);
        } catch (JSONException e) {
            throw new IOException("login json: " + e.getMessage());
        }
        byte[] payload = body.toString().getBytes(StandardCharsets.UTF_8);
        try (OutputStream os = c.getOutputStream()) {
            os.write(payload);
        }
        int code = c.getResponseCode();
        drain(c);
        c.disconnect();
        return code;
    }

    /** GET /api/plugins/conduit_push/device/next; returns the parsed JSON or throws. */
    JSONObject next(String device, String name, String model, String android, String root, String caps,
                    int waitS) throws IOException {
        try {
            StringBuilder q = new StringBuilder("/api/plugins/conduit_push/device/next");
            q.append("?device=").append(enc(device));
            q.append("&name=").append(enc(name));
            q.append("&model=").append(enc(model));
            q.append("&android=").append(enc(android));
            q.append("&root=").append(enc(root));
            q.append("&caps=").append(enc(caps));
            q.append("&wait=").append(waitS);
            HttpURLConnection c = open(q.toString(), (waitS + 15) * 1000);
            c.setRequestMethod("GET");
            int code = c.getResponseCode();
            if (code != 200) {
                drain(c);
                c.disconnect();
                throw new HttpStatusException(code);
            }
            String text = readAll(c);
            c.disconnect();
            return new JSONObject(text);
        } catch (JSONException e) {
            throw new IOException("bad next json: " + e.getMessage());
        }
    }

    /** POST /api/plugins/conduit_push/device/result. */
    boolean postResult(String device, String id, boolean ok, String out, String err, long ms)
            throws IOException {
        try {
            JSONObject result = new JSONObject();
            result.put("ok", ok);
            result.put("out", out == null ? "" : out);
            result.put("err", err == null ? "" : err);
            result.put("ms", ms);
            JSONObject body = new JSONObject();
            body.put("device", device);
            body.put("id", id);
            body.put("result", result);
            HttpURLConnection c = open("/api/plugins/conduit_push/device/result", 15000);
            c.setRequestMethod("POST");
            c.setDoOutput(true);
            c.setRequestProperty("Content-Type", "application/json");
            byte[] payload = body.toString().getBytes(StandardCharsets.UTF_8);
            try (OutputStream os = c.getOutputStream()) {
                os.write(payload);
            }
            int code = c.getResponseCode();
            drain(c);
            c.disconnect();
            return code == 200;
        } catch (JSONException e) {
            throw new IOException("bad result json: " + e.getMessage());
        }
    }

    private static String enc(String s) {
        try {
            return URLEncoder.encode(s == null ? "" : s, "UTF-8");
        } catch (Exception e) {
            return "";
        }
    }

    static final class HttpStatusException extends IOException {
        final int code;

        HttpStatusException(int code) {
            super("HTTP " + code);
            this.code = code;
        }
    }
}

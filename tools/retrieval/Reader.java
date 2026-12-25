import com.google.gson.Gson;
import com.google.gson.JsonObject;
import dev.parallax.app.discovery.ArticleText;
import dev.parallax.app.discovery.PublicWeb;
import okhttp3.*;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;

/** JVM bridge to the app's URL rules and article extractor. No account credentials. */
class Reader {
    private static final PublicWeb web = PublicWeb.INSTANCE;
    private static final Gson gson = new Gson();
    private static final int limit = 2 * 1024 * 1024;

    static OkHttpClient client() {
        var builder = web.getClient$app_debug().newBuilder();
        // Only opt in where the trusted network proxy enforces public destinations.
        if ("1".equals(System.getenv("TRUST_PUBLIC_PROXY"))) {
            URI proxy = URI.create(System.getenv("HTTPS_PROXY"));
            if (!"http".equals(proxy.getScheme()) || proxy.getUserInfo() != null)
                throw new IllegalArgumentException("Expected trusted HTTP CONNECT proxy");
            builder.proxy(new Proxy(Proxy.Type.HTTP, new InetSocketAddress(proxy.getHost(), proxy.getPort())))
                   .dns(Dns.SYSTEM);
        }
        return builder.build();
    }

    static String fetch(OkHttpClient client, String raw, JsonObject row) throws IOException {
        HttpUrl url = web.cleanUrl(raw);
        for (int hop = 0; hop <= 5; hop++) {
            row.addProperty("final", url.toString());
            row.addProperty("publisher", web.publisher(url.toString()));
            if (url.encodedPath().toLowerCase(Locale.ROOT).endsWith(".pdf")) return "pdf";
            var request = new Request.Builder().url(url).header("User-Agent", "Parallax/0.2 (article reader)")
                .header("Accept", "text/html,application/xhtml+xml").header("DNT", "1")
                .header("Sec-GPC", "1").build();
            try (var response = client.newCall(request).execute()) {
                if (response.isRedirect()) {
                    String location = response.header("Location");
                    var next = location == null ? null : url.resolve(location);
                    if (next == null || !next.isHttps()) return "unsafe_redirect";
                    url = web.cleanUrl(next.toString());
                    continue;
                }
                if (response.code() != 200) return "http_" + response.code();
                var body = response.body();
                var type = body.contentType();
                if (type == null || !Set.of("html", "xhtml+xml").contains(type.subtype())) return "non_html";
                if (body.contentLength() > limit) return "oversize";
                byte[] bytes = body.byteStream().readNBytes(limit + 1);
                if (bytes.length > limit) return "oversize";
                var html = new String(bytes, type.charset(StandardCharsets.UTF_8));
                try {
                    var article = ArticleText.INSTANCE.extract(url.toString(), html, raw);
                    if (article.getRestricted()) return "restricted";
                    row.addProperty("title", article.getTitle());
                    row.addProperty("date", article.getPublishedAt());
                    row.add("sentences", gson.toJsonTree(article.getSentences()));
                    return "readable";
                } catch (Exception e) {
                    return "extraction_failed";
                }
            }
        }
        return "redirect_limit";
    }

    public static void main(String[] args) throws Exception {
        var client = client();
        var pool = Executors.newFixedThreadPool(3);
        var tasks = new ArrayList<Future<?>>();
        try (var input = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8))) {
            for (String line : input.lines().toList()) {
                var item = gson.fromJson(line, JsonObject.class);
                String id = item.get("id").getAsString();
                if (!id.matches("[a-f0-9]{16}")) throw new IllegalArgumentException();
                Path target = Path.of(args[0], id + ".json");
                if (Files.exists(target)) continue;
                tasks.add(pool.submit(() -> {
                    long start = System.nanoTime();
                    String status;
                    try {
                        status = fetch(client, item.get("url").getAsString(), item);
                    } catch (InterruptedIOException e) {
                        status = "timeout";
                    } catch (IOException | IllegalArgumentException e) {
                        status = "url_or_io_error";
                    }
                    item.addProperty("seconds", (System.nanoTime() - start) / 1e9);
                    item.addProperty("status", status);
                    var tmp = Files.writeString(target.resolveSibling(id + ".tmp"), gson.toJson(item));
                    Files.move(tmp, target, StandardCopyOption.ATOMIC_MOVE);
                    return null;
                }));
            }
            for (var task : tasks) task.get();
        } finally {
            pool.shutdown();
            client.connectionPool().evictAll();
        }
    }
}

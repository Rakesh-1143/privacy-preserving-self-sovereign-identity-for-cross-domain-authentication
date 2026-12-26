package webui;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;

import org.json.JSONArray;
import org.json.JSONObject;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

/**
 * Small local web server for the review demo: one page that runs the original DisIMS
 * and the proposed PPSSI-CDA side by side, step by step. Uses only the JDK's built-in
 * HTTP server, so no extra libraries are needed.
 *
 * <pre>
 *   mvn -q compile exec:java -Dexec.mainClass=webui.DemoServer            (http://localhost:8080)
 *   mvn -q compile exec:java -Dexec.mainClass=webui.DemoServer -Dexec.args=9090
 * </pre>
 *
 * API (JSON): POST /api/{disims|ppssi}/step/{n} with {"disclose":["degree",...]},
 * POST /api/{disims|ppssi}/reset, POST /api/reset, GET /api/state.
 * "Try it yourself": POST /api/try/issue, POST /api/try/verify, POST /api/try/photo (certificate picture check),
 * POST /api/try/revoke, POST /api/try/reset (see {@link TryItLab}).
 * Role portals: POST /api/portal/{action} (see {@link Portal#handle}).
 * Run with a second argument (ppssi-eth.properties) to use the deployed Solidity contracts on Ethereum.
 * The portals save their data in the folder ppssi-data (see {@link DataStore}); -Dppssi.data=folder changes it.
 * GET /api/code returns the source code shown on the pages (see {@link CodeCatalog}).
 * POST /api/disims/algorithms runs the eight base-paper algorithms once (see {@link BaseAlgorithms}).
 */
public class DemoServer {

    private final DisIMSScenario disims = new DisIMSScenario();
    private final PPSSIScenario ppssi = new PPSSIScenario();
    private final TryItLab lab = new TryItLab();
    private final Portal portal;

    public DemoServer() {
        this(null, null);
    }

    /**
     * @param ethProperties null for the in-memory ledger, or ppssi-eth.properties of a deployed chain
     * @param dataFolder    where the portals keep their data, or null to keep it in memory only
     */
    public DemoServer(String ethProperties, Path dataFolder) {
        this.portal = new Portal(ethProperties, dataFolder);
    }
    private HttpServer server;

    public static void main(String[] args) throws Exception {
        int port = args.length > 0 ? Integer.parseInt(args[0]) : 8080;
        DemoServer s = new DemoServer(args.length > 1 ? args[1] : null, Path.of(System.getProperty("ppssi.data", "ppssi-data")));
        s.start(port);
        System.out.println("PPSSI-CDA demo page: http://localhost:" + s.port() + "/  (press Ctrl+C to stop)");
    }

    public void start(int port) throws IOException {
        // [Technology] REST API (JDK HTTP server): the portals talk to the protocol through JSON over HTTP
        server = HttpServer.create(new InetSocketAddress("localhost", port), 0);
        server.createContext("/api/", this::api);
        server.createContext("/", this::files);
        server.start();
    }

    public int port() {
        return server.getAddress().getPort();
    }

    public void stop() {
        server.stop(0);
        portal.close();
    }

    private Scenario scenario(String name) {
        return switch (name) {
            case "disims" -> disims;
            case "ppssi" -> ppssi;
            default -> throw new IllegalArgumentException("unknown system " + name);
        };
    }

    private void api(HttpExchange ex) throws IOException {
        String[] p = ex.getRequestURI().getPath().split("/"); // "", "api", ...
        JSONObject out;
        int code = 200;
        try {
            if (p.length == 3 && p[2].equals("state")) {
                out = new JSONObject().put("disims", disims.nextStep()).put("ppssi", ppssi.nextStep())
                        .put("steps", Scenario.STEPS);
            } else if (p.length == 3 && p[2].equals("code")) {
                out = CodeCatalog.toJSON();
            } else if (!"POST".equals(ex.getRequestMethod())) {
                code = 405;
                out = new JSONObject().put("ok", false).put("error", "use POST");
            } else if (p.length == 4 && p[2].equals("try")) {
                String body = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
                JSONObject in = body.isBlank() ? new JSONObject() : new JSONObject(body);
                out = switch (p[3]) {
                    case "issue" -> lab.issue(in);
                    case "verify" -> lab.verify(in);
                    case "photo" -> lab.verifyPhoto(in);
                    case "revoke" -> lab.revoke(in);
                    case "reset" -> {
                        lab.reset();
                        yield new JSONObject().put("ok", true);
                    }
                    default -> throw new NoSuchElementException();
                };
            } else if (p.length == 4 && p[2].equals("portal")) {
                String body = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
                out = portal.handle(p[3], body.isBlank() ? new JSONObject() : new JSONObject(body));
            } else if (p.length == 4 && p[2].equals("disims") && p[3].equals("algorithms")) {
                out = BaseAlgorithms.runAll();
            } else if (p.length == 3 && p[2].equals("reset")) {
                disims.reset();
                ppssi.reset();
                out = new JSONObject().put("ok", true);
            } else if (p.length == 4 && p[3].equals("reset")) {
                scenario(p[2]).reset();
                out = new JSONObject().put("ok", true);
            } else if (p.length == 5 && p[3].equals("step")) {
                String body = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
                List<String> disclose = new ArrayList<>();
                if (!body.isBlank()) {
                    JSONArray a = new JSONObject(body).optJSONArray("disclose");
                    for (int i = 0; a != null && i < a.length(); i++) {
                        disclose.add(a.getString(i));
                    }
                }
                out = scenario(p[2]).run(Integer.parseInt(p[4]), disclose).toJSON();
            } else {
                code = 404;
                out = new JSONObject().put("ok", false).put("error", "not found");
            }
        } catch (NoSuchElementException e) {
            code = 404;
            out = new JSONObject().put("ok", false).put("error", "not found");
        } catch (PPSSI.ledger.LedgerException e) {
            code = 409;
            out = new JSONObject().put("ok", false).put("error", "Smart contract refused: " + e.getMessage());
        } catch (IllegalStateException e) {
            code = 409;
            out = new JSONObject().put("ok", false).put("error", e.getMessage());
        } catch (IllegalArgumentException e) {
            code = 400;
            out = new JSONObject().put("ok", false).put("error", e.getMessage());
        } catch (Exception e) {
            code = 500;
            out = new JSONObject().put("ok", false).put("error", e.getClass().getSimpleName() + ": " + e.getMessage());
        }
        send(ex, code, "application/json; charset=utf-8", out.toString().getBytes(StandardCharsets.UTF_8));
    }

    private static final Map<String, String> TYPES = Map.of(
            "html", "text/html; charset=utf-8", "css", "text/css; charset=utf-8",
            "js", "application/javascript; charset=utf-8", "svg", "image/svg+xml",
            "png", "image/png", "jpg", "image/jpeg", "jpeg", "image/jpeg");

    private void files(HttpExchange ex) throws IOException {
        String path = ex.getRequestURI().getPath();
        if (path.equals("/")) {
            path = "/index.html";
        }
        if (path.contains("..") || !path.matches("/[A-Za-z0-9._-]+")) {
            send(ex, 404, "text/plain", "not found".getBytes());
            return;
        }
        String name = path.substring(1);
        String ext = name.substring(name.lastIndexOf('.') + 1).toLowerCase();
        byte[] data = null;
        // The college logo can be dropped into the folder you start the server from:
        // logo.png / logo.jpg / logo.svg next to pom.xml.
        if (name.startsWith("logo.")) {
            Path local = Path.of(name);
            if (Files.isRegularFile(local)) {
                data = Files.readAllBytes(local);
            }
        }
        if (data == null) {
            try (InputStream in = DemoServer.class.getResourceAsStream("/webui/" + name)) {
                if (in != null) {
                    data = in.readAllBytes();
                }
            }
        }
        if (data == null) {
            send(ex, 404, "text/plain", "not found".getBytes());
            return;
        }
        send(ex, 200, TYPES.getOrDefault(ext, "application/octet-stream"), data);
    }

    private static void send(HttpExchange ex, int code, String type, byte[] body) throws IOException {
        ex.getResponseHeaders().set("Content-Type", type);
        ex.getResponseHeaders().set("Cache-Control", "no-store");
        ex.sendResponseHeaders(code, body.length);
        try (OutputStream os = ex.getResponseBody()) {
            os.write(body);
        }
    }
}

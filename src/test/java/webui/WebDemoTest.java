package webui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;

import org.json.JSONObject;
import org.junit.Test;

/** Every step of the web demo runs the real code and gives the expected answer. */
public class WebDemoTest {

    private static final List<String> DISCLOSE = List.of("degree", "graduationYear");

    @Test
    public void disimsStepsGiveExpectedAnswers() throws Exception {
        DisIMSScenario s = new DisIMSScenario();
        String[] expected = { "DONE", "DONE", "TRUE", "TRUE", "NEW PSEUDONYM", "FALSE", "TRUE", "FALSE", "TRUE",
                "TRUE", "TRUE", "TRUE" };
        for (int i = 1; i <= Scenario.STEPS; i++) {
            StepResult r = s.run(i, DISCLOSE);
            System.out.println("DisIMS " + i + ": " + r.verdict() + " / " + r.assessment());
            assertEquals("DisIMS step " + i, expected[i - 1], r.verdict());
        }
    }

    @Test
    public void ppssiStepsGiveExpectedAnswers() throws Exception {
        PPSSIScenario s = new PPSSIScenario();
        String[] expected = { "DONE", "DONE", "TRUE", "ACCEPTED", "NEW PSEUDONYM", "REJECTED", "REJECTED",
                "REJECTED", "REJECTED", "REJECTED", "REJECTED", "ACCEPTED" };
        for (int i = 1; i <= Scenario.STEPS; i++) {
            StepResult r = s.run(i, DISCLOSE);
            System.out.println("PPSSI-CDA " + i + ": " + r.verdict() + " / " + r.assessment());
            assertEquals("PPSSI-CDA step " + i, expected[i - 1], r.verdict());
            assertEquals("PPSSI-CDA step " + i + " should behave safely", i <= 2 ? "info" : "ok", r.assessment());
        }
    }

    @Test
    public void serverRunsStepsInOrderAndServesThePage() throws Exception {
        DemoServer server = new DemoServer();
        server.start(0);
        try {
            HttpClient c = HttpClient.newHttpClient();
            String base = "http://localhost:" + server.port();
            HttpResponse<String> page = c.send(HttpRequest.newBuilder(URI.create(base + "/")).build(),
                    HttpResponse.BodyHandlers.ofString());
            assertEquals(200, page.statusCode());
            assertTrue(page.body().contains("PPSSI-CDA"));
            HttpResponse<String> early = c.send(HttpRequest.newBuilder(URI.create(base + "/api/ppssi/step/3"))
                    .POST(HttpRequest.BodyPublishers.noBody()).build(), HttpResponse.BodyHandlers.ofString());
            assertEquals(409, early.statusCode());
            HttpResponse<String> one = c.send(HttpRequest.newBuilder(URI.create(base + "/api/disims/step/1"))
                    .POST(HttpRequest.BodyPublishers.ofString("{\"disclose\":[\"degree\"]}")).build(),
                    HttpResponse.BodyHandlers.ofString());
            assertEquals(200, one.statusCode());
            assertEquals("DONE", new JSONObject(one.body()).getString("verdict"));
        } finally {
            server.stop();
        }
    }

    @Test
    public void tryItYourselfIssuesVerifiesAndCatchesTampering() {
        TryItLab lab = new TryItLab();
        JSONObject claims = new JSONObject().put("name", "Test Student").put("rollNumber", "21001A0599")
                .put("degree", "B.Tech CSE").put("graduationYear", "2026");
        JSONObject issued = lab.issue(new JSONObject().put("issuer", "jntua").put("claims", claims));
        String id = issued.getString("credentialId");
        String vc = issued.getString("credential");
        org.json.JSONArray shown = new org.json.JSONArray().put("degree").put("graduationYear");

        JSONObject ok = lab.verify(new JSONObject().put("credentialId", id).put("credential", vc).put("disclose", shown));
        assertEquals("VALID", ok.getString("headline"));

        JSONObject edited = new JSONObject(vc);
        edited.getJSONObject("credentialSubject").put("graduationYear", "2020");
        JSONObject bad = lab.verify(new JSONObject().put("credentialId", id).put("credential", edited.toString())
                .put("disclose", shown));
        assertEquals("TAMPERED", bad.getString("headline"));
        assertTrue(!bad.getBoolean("accepted"));

        JSONObject fake = lab.issue(new JSONObject().put("issuer", "fake-univ").put("claims", claims));
        JSONObject fr = lab.verify(new JSONObject().put("credentialId", fake.getString("credentialId"))
                .put("credential", fake.getString("credential")).put("disclose", shown));
        assertEquals("UNTRUSTED ISSUER", fr.getString("headline"));
    }

    @Test
    public void allEightBaseAlgorithmsRunFromTheWebsite() {
        JSONObject r = BaseAlgorithms.runAll();
        org.json.JSONArray a = r.getJSONArray("algorithms");
        String[] names = { "Setup", "CKeyGen", "UKeyGen", "Issue", "UserVerify", "Show", "Check", "MintVerify" };
        assertEquals(names.length, a.length());
        for (int i = 0; i < names.length; i++) {
            assertEquals(names[i], a.getJSONObject(i).getString("name"));
            assertTrue(names[i] + " should pass", a.getJSONObject(i).getBoolean("ok"));
        }
        assertTrue(r.getBoolean("allPassed"));
    }
}

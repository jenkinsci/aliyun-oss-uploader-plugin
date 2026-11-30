package org.inurl.jenkins.plugin;

import com.sun.net.httpserver.HttpServer;
import hudson.Launcher;
import hudson.model.AbstractBuild;
import hudson.model.BuildListener;
import hudson.model.FreeStyleBuild;
import hudson.model.FreeStyleProject;
import hudson.model.Result;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.jvnet.hudson.test.JenkinsRule;
import org.jvnet.hudson.test.TestBuilder;
import org.jvnet.hudson.test.junit.jupiter.WithJenkins;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

@WithJenkins
class UploadBranchesTest {

    @Test
    void uploadsNestedDirectoriesToEveryDestination(JenkinsRule jenkins) throws Exception {
        Map<String, String> uploads = new ConcurrentHashMap<>();
        HttpServer server = server(uploads, new AtomicInteger(), 0);
        try {
            FreeStyleBuild build = build(jenkins, server, "/tree", "/first,/second", "0",
                    Map.of("tree/top.txt", "top", "tree/nested/deep.txt", "deep"));
            jenkins.assertBuildStatusSuccess(build);
            assertEquals(Map.of("/test-bucket/first/top.txt", "top",
                    "/test-bucket/first/nested/deep.txt", "deep",
                    "/test-bucket/second/top.txt", "top",
                    "/test-bucket/second/nested/deep.txt", "deep"), uploads);
        } finally {
            server.stop(0);
        }
    }

    @Test
    void retriesFailedUploadAndEventuallySucceeds(JenkinsRule jenkins) throws Exception {
        AtomicInteger attempts = new AtomicInteger();
        Map<String, String> uploads = new ConcurrentHashMap<>();
        HttpServer server = server(uploads, attempts, 1);
        try {
            FreeStyleBuild build = build(jenkins, server, "/file.txt", "//file.txt", "1",
                    Map.of("file.txt", "retry-body"));
            jenkins.assertBuildStatusSuccess(build);
            assertEquals(2, attempts.get());
            assertEquals("retry-body", uploads.get("/test-bucket/file.txt"));
            jenkins.assertLogContains("upload retrying (1/1)", build);
        } finally {
            server.stop(0);
        }
    }

    @Test
    void exhaustedRetriesFailBuildAndUnsetValuesDefaultToThree(JenkinsRule jenkins) throws Exception {
        for (String retries : new String[] {"0", "1", null, ""}) {
            AtomicInteger attempts = new AtomicInteger();
            HttpServer server = server(new ConcurrentHashMap<>(), attempts, Integer.MAX_VALUE);
            try {
                FreeStyleBuild build = build(jenkins, server, "/file.txt", "/file.txt", retries,
                        Map.of("file.txt", "body"));
                jenkins.assertBuildStatus(Result.FAILURE, build);
                assertEquals(retries == null || retries.isEmpty() ? 4 : Integer.parseInt(retries) + 1,
                        attempts.get());
                jenkins.assertLogContains("upload fail, more than the max of retries", build);
            } finally {
                server.stop(0);
            }
        }
    }

    private HttpServer server(Map<String, String> uploads, AtomicInteger attempts, int failures) throws IOException {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            try {
                String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
                assertEquals("PUT", exchange.getRequestMethod());
                if (attempts.incrementAndGet() <= failures) {
                    // OSS does not retry a 403 internally, so requests measure the plugin's retry policy.
                    byte[] error = ("<Error><Code>AccessDenied</Code><Message>Test denial</Message>"
                            + "<RequestId>test-request</RequestId></Error>").getBytes(StandardCharsets.UTF_8);
                    exchange.sendResponseHeaders(403, error.length);
                    exchange.getResponseBody().write(error);
                } else {
                    assertTrue(uploads.putIfAbsent(exchange.getRequestURI().getPath(), body) == null);
                    exchange.getResponseHeaders().set("ETag", "\"d41d8cd98f00b204e9800998ecf8427e\"");
                    exchange.sendResponseHeaders(200, -1);
                }
            } finally {
                exchange.close();
            }
        });
        server.start();
        return server;
    }

    private FreeStyleBuild build(JenkinsRule jenkins, HttpServer server, String local, String remote,
            String retries, Map<String, String> files) throws Exception {
        FreeStyleProject project = jenkins.createFreeStyleProject();
        project.getBuildersList().add(new TestBuilder() {
            @Override
            public boolean perform(AbstractBuild<?, ?> build, Launcher launcher, BuildListener listener)
                    throws IOException, InterruptedException {
                for (Map.Entry<String, String> file : files.entrySet()) {
                    build.getWorkspace().child(file.getKey()).getParent().mkdirs();
                    build.getWorkspace().child(file.getKey()).write(file.getValue(), "UTF-8");
                }
                return true;
            }
        });
        project.getPublishersList().add(new OSSPublisher("http://127.0.0.1:" + server.getAddress().getPort(),
                "test-key", "test-secret", "test-bucket", local, remote, retries));
        return project.scheduleBuild2(0).get();
    }
}

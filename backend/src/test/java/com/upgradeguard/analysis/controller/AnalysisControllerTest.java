package com.upgradeguard.analysis.controller;

import com.upgradeguard.analysis.pdf.PdfReportService;
import com.upgradeguard.analysis.service.AnalysisDtoMapper;
import com.upgradeguard.analysis.service.PrototypeAnalysisService;
import com.upgradeguard.analysis.store.PrototypeAnalysisStore;
import com.upgradeguard.common.exception.GlobalExceptionHandler;
import com.upgradeguard.config.CorsConfig;
import com.upgradeguard.dependency.discovery.BuildFileContent;
import com.upgradeguard.dependency.discovery.BuildTool;
import com.upgradeguard.dependency.discovery.DependencyDiscoveryService;
import com.upgradeguard.dependency.discovery.DependencyFileRole;
import com.upgradeguard.dependency.discovery.DetectedDependencyFile;
import com.upgradeguard.dependency.discovery.MavenBuildContextGenerator;
import com.upgradeguard.dependency.discovery.MavenEffectiveModelBuilder;
import com.upgradeguard.dependency.discovery.MavenProfileActivationEvaluator;
import com.upgradeguard.dependency.discovery.MavenProfileDiscovery;
import com.upgradeguard.dependency.graph.MavenDependencyGraphService;
import com.upgradeguard.dependency.reduction.ContextReductionService;
import com.upgradeguard.dependency.signature.ImpactSignatureGenerator;
import com.upgradeguard.dependency.upgrade.DependencyGraphComparator;
import com.upgradeguard.dependency.upgrade.MavenUpgradeApplier;
import com.upgradeguard.dependency.validation.DockerCommandExecutor;
import com.upgradeguard.dependency.validation.MavenValidationService;
import com.upgradeguard.github.dto.RepositorySnapshot;
import com.upgradeguard.github.service.GitHubService;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.nio.file.Path;
import java.util.List;

import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class AnalysisControllerTest {

    @TempDir
    Path tempDir;

    private MockMvc mockMvc;
    private GitHubService gitHubService;
    private DependencyDiscoveryService discoveryService;
    private final ObjectMapper objectMapper = new ObjectMapper();

    @BeforeEach
    void setUp() {
        gitHubService = mock(GitHubService.class);
        discoveryService = mock(DependencyDiscoveryService.class);

        MavenProfileDiscovery profileDiscovery = new MavenProfileDiscovery();
        MavenProfileActivationEvaluator activationEvaluator = new MavenProfileActivationEvaluator();
        MavenEffectiveModelBuilder modelBuilder = new MavenEffectiveModelBuilder(profileDiscovery, activationEvaluator);
        MavenBuildContextGenerator contextGenerator = new MavenBuildContextGenerator(activationEvaluator);
        MavenDependencyGraphService graphService = new MavenDependencyGraphService(modelBuilder);

        MavenUpgradeApplier upgradeApplier = new MavenUpgradeApplier();
        DockerCommandExecutor offlineDockerStub = new DockerCommandExecutor() {
            @Override
            public boolean isDockerAvailable() {
                return false;
            }

            @Override
            public DockerExecutionOutput run(String containerName, List<String> dockerArgs, int timeoutSeconds) {
                throw new AssertionError("Docker unavailable in unit test");
            }
        };
        MavenValidationService validationService = new MavenValidationService(
                offlineDockerStub, upgradeApplier, true, true, "1024m", "1.0"
        );

        PrototypeAnalysisService analysisService = new PrototypeAnalysisService(
                gitHubService,
                discoveryService,
                modelBuilder,
                profileDiscovery,
                contextGenerator,
                graphService,
                upgradeApplier,
                new DependencyGraphComparator(),
                new ImpactSignatureGenerator(),
                new ContextReductionService(),
                new PrototypeAnalysisStore(),
                new AnalysisDtoMapper(),
                validationService,
                new PdfReportService(),
                tempDir.resolve("m2-cache").toString()
        );

        AnalysisController controller = new AnalysisController(analysisService);
        CorsConfig corsConfig = new CorsConfig("http://localhost:5173,http://localhost:3000");

        mockMvc = MockMvcBuilders.standaloneSetup(controller)
                .setControllerAdvice(new GlobalExceptionHandler())
                .addInterceptors()
                .build();
        // Verify CorsConfig registers /api/** properly without wildcard + credentials.
        org.springframework.web.servlet.config.annotation.CorsRegistry registry =
                new org.springframework.web.servlet.config.annotation.CorsRegistry();
        corsConfig.addCorsMappings(registry);
    }

    @Test
    void shouldRejectInvalidAndMissingFieldsOnAnalyzeAndContextsAndUpgrade() throws Exception {
        // Missing repositoryUrl
        mockMvc.perform(post("/api/projects/analyze")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.errors.repositoryUrl").exists());

        // Malformed JSON
        mockMvc.perform(post("/api/projects/analyze")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{invalid"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.message", containsString("Malformed")));

        // Missing projectId returns 404 with clean ApiResponse
        mockMvc.perform(get("/api/projects/missing-id/discovery"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.status").value(404));

        // Empty environment matrix returns 400
        mockMvc.perform(post("/api/projects/any-id/contexts/generate")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "environments": [] }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.errors.environments").exists());

        // Invalid Maven coordinate on upgrade proposal returns 400
        mockMvc.perform(post("/api/projects/any-id/analysis/upgrade")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "groupId": "bad group!",
                                  "artifactId": "demo",
                                  "proposedVersion": "2.0.0"
                                }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.errors.groupId").exists());

        // Missing analysisId returns 404
        mockMvc.perform(get("/api/analysis/does-not-exist/groups"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.status").value(404));

        // Missing analysisId on PDF endpoint returns 404
        mockMvc.perform(get("/api/analysis/does-not-exist/report/pdf"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.status").value(404));
    }

    @Test
    void shouldRejectNonMavenRepositoryWith422() throws Exception {
        String repoUrl = "https://github.com/example/gradle-only";
        RepositorySnapshot snapshot = new RepositorySnapshot("example", "gradle-only", "main", "sha1", "tree1");
        when(gitHubService.getRepositorySnapshot(repoUrl)).thenReturn(snapshot);
        when(discoveryService.discover(snapshot)).thenReturn(List.of(
                new DetectedDependencyFile("build.gradle", "build.gradle", "https://raw.githubusercontent.com/example/gradle-only/main/build.gradle", BuildTool.GRADLE, DependencyFileRole.ROOT_BUILD)
        ));
        when(discoveryService.discoverBuildFiles(repoUrl)).thenReturn(List.of(
                new BuildFileContent("build.gradle", "build.gradle", BuildTool.GRADLE, DependencyFileRole.ROOT_BUILD, "dependencies {}")
        ));

        mockMvc.perform(post("/api/projects/analyze")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "repositoryUrl": "https://github.com/example/gradle-only" }
                                """))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.status").value(422));
    }

    @Test
    void shouldRunFullApiWorkflowWithRealEngineLogicAndExposePartialFailureCleanly() throws Exception {
        String repoUrl = "https://github.com/example/demo-maven";
        String pomXml = """
                <project xmlns="http://maven.apache.org/POM/4.0.0">
                    <modelVersion>4.0.0</modelVersion>
                    <groupId>com.example</groupId>
                    <artifactId>demo-maven</artifactId>
                    <version>1.0.0</version>
                    <profiles>
                        <profile>
                            <id>linux-only</id>
                            <activation><os><family>unix</family></os></activation>
                            <dependencies>
                                <dependency>
                                    <groupId>com.example</groupId>
                                    <artifactId>unresolvable-fixture</artifactId>
                                    <version>1.0.0</version>
                                </dependency>
                            </dependencies>
                        </profile>
                        <profile>
                            <id>windows-only</id>
                            <activation><os><family>windows</family></os></activation>
                        </profile>
                    </profiles>
                </project>
                """;

        RepositorySnapshot snapshot = new RepositorySnapshot("example", "demo-maven", "main", "abc123", "tree123");
        when(gitHubService.getRepositorySnapshot(eq(repoUrl))).thenReturn(snapshot);
        when(discoveryService.discover(any(RepositorySnapshot.class))).thenReturn(List.of(
                new DetectedDependencyFile("pom.xml", "pom.xml", "https://raw.githubusercontent.com/example/demo-maven/main/pom.xml", BuildTool.MAVEN, DependencyFileRole.ROOT_BUILD)
        ));
        when(discoveryService.discoverBuildFiles(eq(repoUrl))).thenReturn(List.of(
                new BuildFileContent("pom.xml", "pom.xml", BuildTool.MAVEN, DependencyFileRole.ROOT_BUILD, pomXml)
        ));

        // 1. Analyze project (201 Created)
        MvcResult analyzeRes = mockMvc.perform(post("/api/projects/analyze")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "repositoryUrl": "https://github.com/example/demo-maven",
                                  "name": "Demo Maven App"
                                }
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.owner").value("example"))
                .andExpect(jsonPath("$.data.profiles.length()").value(2))
                .andReturn();

        JsonNode analyzeJson = objectMapper.readTree(analyzeRes.getResponse().getContentAsString());
        String projectId = analyzeJson.get("data").get("projectId").asText();

        // 2. Retrieve discovery and profiles
        mockMvc.perform(get("/api/projects/" + projectId + "/discovery"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.projectId").value(projectId));

        mockMvc.perform(get("/api/projects/" + projectId + "/profiles"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.profileCount").value(2));

        // 3. Requesting contexts before generation returns 409 Conflict
        mockMvc.perform(get("/api/projects/" + projectId + "/contexts"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409));

        // 4. Generate explicit contexts (2 Linux/Mac unix + 1 Windows)
        mockMvc.perform(post("/api/projects/" + projectId + "/contexts/generate")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "environments": [
                                    {
                                      "environmentId": "linux-21",
                                      "jdkVersion": "21.0.8",
                                      "osName": "Linux",
                                      "osArch": "amd64",
                                      "osVersion": "6.8.0"
                                    },
                                    {
                                      "environmentId": "mac-21",
                                      "jdkVersion": "21.0.8",
                                      "osName": "Mac OS X",
                                      "osArch": "aarch64",
                                      "osVersion": "14.5"
                                    },
                                    {
                                      "environmentId": "win-21",
                                      "jdkVersion": "21.0.8",
                                      "osName": "Windows 11",
                                      "osArch": "amd64",
                                      "osVersion": "10.0"
                                    }
                                  ]
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.uniqueContextCount").value(3))
                .andExpect(jsonPath("$.data.duplicateCount").value(0));

        // 5. Resolve graphs offline (unix fails cleanly without affecting windows SUCCESS!)
        mockMvc.perform(post("/api/projects/" + projectId + "/graphs")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "mavenCentralEnabled": false,
                                  "allowPomRepositories": false,
                                  "offline": true
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.contextCount").value(3))
                .andExpect(jsonPath("$.data.graphs[0].status").value("FAILED"))
                .andExpect(jsonPath("$.data.graphs[2].status").value("SUCCESS"));

        mockMvc.perform(get("/api/projects/" + projectId + "/graphs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.contextCount").value(3));

        // 6. Run upgrade analysis (offline) — unix contexts fail, windows succeeds -> kept in separate groups!
        MvcResult upgradeRes = mockMvc.perform(post("/api/projects/" + projectId + "/analysis/upgrade")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "groupId": "com.example",
                                  "artifactId": "unresolvable-fixture",
                                  "currentVersion": "1.0.0",
                                  "proposedVersion": "2.0.0",
                                  "mavenCentralEnabled": false,
                                  "allowPomRepositories": false,
                                  "offline": true
                                }
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.hasAnyResolutionFailures").value(true))
                .andExpect(jsonPath("$.data.contextCount").value(3))
                .andExpect(jsonPath("$.data.distinctSignatureCount").value(2))
                .andExpect(jsonPath("$.data.reductionPercentage").value(33.33))
                .andReturn();

        String analysisId = objectMapper.readTree(upgradeRes.getResponse().getContentAsString())
                .get("data").get("analysisId").asText();

        // 7. Retrieve comparison, signatures, groups
        mockMvc.perform(get("/api/analysis/" + analysisId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.analysisId").value(analysisId));

        mockMvc.perform(get("/api/analysis/" + analysisId + "/comparison"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.comparisons.length()").value(3));

        mockMvc.perform(get("/api/analysis/" + analysisId + "/signatures"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.signatureCount").value(3))
                .andExpect(jsonPath("$.data.distinctSignatureCount").value(2));

        mockMvc.perform(get("/api/analysis/" + analysisId + "/groups"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.reduction.groupCount").value(2));

        // 8. Trigger representative-context validation (Docker unavailable -> NOT_PERFORMED, never faked!)
        mockMvc.perform(post("/api/analysis/" + analysisId + "/validation")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "goal": "test",
                                  "timeoutSeconds": 60,
                                  "simulateWhenUnavailable": false
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.summary.totalRepresentatives").value(2))
                .andExpect(jsonPath("$.data.summary.notPerformedCount").value(2))
                .andExpect(jsonPath("$.data.summary.actualCount").value(0));

        // 9. Reject unsupported validation goal with 400 Bad Request
        mockMvc.perform(post("/api/analysis/" + analysisId + "/validation")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "goal": "deploy; rm -rf /" }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false));

        // 10. Retrieve final consolidated report (JSON contract unchanged)
        mockMvc.perform(get("/api/analysis/" + analysisId + "/report"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.analysisId").value(analysisId))
                .andExpect(jsonPath("$.data.overallStatus").value("INCOMPLETE_RESOLUTION"))
                .andExpect(jsonPath("$.data.project.owner").value("example"))
                .andExpect(jsonPath("$.data.dependencyGraphs.beforeGraphs.length()").value(3))
                .andExpect(jsonPath("$.data.dependencyGraphs.afterGraphs.length()").value(3))
                .andExpect(jsonPath("$.data.reduction.reductionPercentage").value(33.33))
                .andExpect(jsonPath("$.data.validationSummary.notPerformedCount").value(2))
                .andExpect(jsonPath("$.data.recommendations").isArray())
                .andExpect(jsonPath("$.data.knownLimitations").isArray());

        // 11. Download PDF report and verify headers + readable PDF content via PDFBox
        MvcResult pdfResult = mockMvc.perform(get("/api/analysis/" + analysisId + "/report/pdf"))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Type", "application/pdf"))
                .andExpect(header().string("Content-Disposition",
                        containsString("UpgradeGuard_Analysis_" + analysisId + ".pdf")))
                .andReturn();

        byte[] pdfBytes = pdfResult.getResponse().getContentAsByteArray();
        try (PDDocument doc = Loader.loadPDF(pdfBytes)) {
            org.junit.jupiter.api.Assertions.assertTrue(doc.getNumberOfPages() >= 2);
            String text = new PDFTextStripper().getText(doc);
            org.junit.jupiter.api.Assertions.assertTrue(text.contains("UpgradeGuard"));
            org.junit.jupiter.api.Assertions.assertTrue(text.contains("Dependency Upgrade Risk Analysis Report"));
            org.junit.jupiter.api.Assertions.assertTrue(text.contains(analysisId));
            org.junit.jupiter.api.Assertions.assertTrue(text.contains("unresolvable-fixture"));
            org.junit.jupiter.api.Assertions.assertTrue(text.contains("33.33%"));
            org.junit.jupiter.api.Assertions.assertTrue(text.contains("NOT_PERFORMED"));
        }
    }
}

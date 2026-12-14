package com.neosoft.neoanalyzer.inventory;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import com.neosoft.neoanalyzer.inventory.StackDetector.Dependency;
import com.neosoft.neoanalyzer.inventory.StackDetector.Detection;
import com.neosoft.neoanalyzer.inventory.StackDetector.StackItem;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.json.JsonMapper;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class StackDetectorTest {

    private final StackDetector detector = new StackDetector(JsonMapper.builder().build());
    @TempDir Path dir;

    private void write(String rel, String content) throws Exception {
        Path p = dir.resolve(rel);
        Files.createDirectories(p.getParent());
        Files.writeString(p, content);
    }

    private static StackItem stack(Detection d, String kind, String name) {
        return d.stack().stream().filter(s -> s.kind().equals(kind) && s.name().equals(name)).findFirst().orElse(null);
    }

    private static Dependency dep(Detection d, String name) {
        return d.dependencies().stream().filter(x -> x.name().equals(name)).findFirst().orElse(null);
    }

    @Test
    void multiModuleMavenWithProperties() throws Exception {
        write("pom.xml", """
                <project>
                  <parent>
                    <groupId>org.springframework.boot</groupId>
                    <artifactId>spring-boot-starter-parent</artifactId>
                    <version>3.4.1</version>
                  </parent>
                  <groupId>com.acme</groupId><artifactId>root</artifactId><version>1.0</version>
                  <packaging>pom</packaging>
                  <properties>
                    <java.version>21</java.version>
                    <jjwt.version>0.12.6</jjwt.version>
                  </properties>
                  <dependencyManagement><dependencies>
                    <dependency><groupId>com.acme</groupId><artifactId>lib</artifactId><version>2.0</version></dependency>
                  </dependencies></dependencyManagement>
                </project>""");
        write("services/auth/pom.xml", """
                <project>
                  <parent><groupId>com.acme</groupId><artifactId>root</artifactId><version>1.0</version></parent>
                  <artifactId>auth</artifactId>
                  <dependencies>
                    <dependency><groupId>org.springframework.boot</groupId><artifactId>spring-boot-starter-web</artifactId></dependency>
                    <dependency><groupId>org.springframework.boot</groupId><artifactId>spring-boot-starter-security</artifactId></dependency>
                    <dependency><groupId>org.springframework.boot</groupId><artifactId>spring-boot-starter-data-jpa</artifactId></dependency>
                    <dependency><groupId>io.jsonwebtoken</groupId><artifactId>jjwt-api</artifactId><version>${jjwt.version}</version></dependency>
                    <dependency><groupId>com.acme</groupId><artifactId>lib</artifactId></dependency>
                    <dependency><groupId>org.postgresql</groupId><artifactId>postgresql</artifactId><scope>runtime</scope></dependency>
                    <dependency><groupId>x</groupId><artifactId>unknown</artifactId><version>${nope}</version></dependency>
                  </dependencies>
                </project>""");
        Detection d = detector.detect(dir, List.of("pom.xml", "services/auth/pom.xml"));

        StackItem boot = stack(d, "FRAMEWORK", "Spring Boot");
        assertEquals("3.4.1", boot.version());
        assertEquals("pom.xml", boot.sourceFile());
        assertNotNull(boot.sourceLine());
        assertEquals("21", stack(d, "RUNTIME", "Java").version());
        assertNotNull(stack(d, "FRAMEWORK", "Spring Security"));
        assertNotNull(stack(d, "FRAMEWORK", "Spring Data JPA"));
        assertNotNull(stack(d, "DATABASE", "PostgreSQL"));
        assertNotNull(stack(d, "BUILD", "Maven"));

        assertEquals("3.4.1", dep(d, "org.springframework.boot:spring-boot-starter-web").version());
        assertEquals("0.12.6", dep(d, "io.jsonwebtoken:jjwt-api").version());
        assertEquals("2.0", dep(d, "com.acme:lib").version());
        assertNull(dep(d, "x:unknown").version());
        assertNull(dep(d, "org.postgresql:postgresql").version());
        assertEquals("services/auth/pom.xml", dep(d, "io.jsonwebtoken:jjwt-api").sourceFile());
        assertTrue(dep(d, "io.jsonwebtoken:jjwt-api").sourceLine() > 3);
        assertEquals("Maven", dep(d, "com.acme:lib").ecosystem());
    }

    @Test
    void packageJsonWithLock() throws Exception {
        write("web/package.json", """
                {
                  "name": "web",
                  "engines": { "node": ">=20.11.0" },
                  "dependencies": {
                    "@angular/core": "^19.1.0",
                    "rxjs": "~7.8.0"
                  },
                  "devDependencies": {
                    "typescript": "^5.7.0"
                  }
                }""");
        write("web/package-lock.json", """
                { "lockfileVersion": 3, "packages": {
                  "node_modules/@angular/core": { "version": "19.1.5" },
                  "node_modules/rxjs": { "version": "7.8.2" } } }""");
        write("web/angular.json", "{}");
        Detection d = detector.detect(dir, List.of("web/package.json", "web/package-lock.json", "web/angular.json"));

        assertEquals("19.1.5", stack(d, "FRAMEWORK", "Angular").version());
        assertEquals("20.11.0", stack(d, "RUNTIME", "Node.js").version());
        assertEquals("19.1.5", dep(d, "@angular/core").version());
        assertEquals("7.8.2", dep(d, "rxjs").version());
        assertEquals("5.7.0", dep(d, "typescript").version());
        assertEquals("dev", dep(d, "typescript").scope());
        assertEquals("npm", dep(d, "rxjs").ecosystem());
        assertEquals("web/package.json", dep(d, "rxjs").sourceFile());
    }

    @Test
    void otherEcosystems() throws Exception {
        write("requirements.txt", "# c\nDjango==4.2.1\nrequests>=2.31\npsycopg2-binary\n");
        write("app/App.csproj", "<Project><PropertyGroup><TargetFramework>net8.0</TargetFramework></PropertyGroup>\n"
                + "<ItemGroup><PackageReference Include=\"Newtonsoft.Json\" Version=\"13.0.3\" /></ItemGroup></Project>");
        write("composer.json", "{\"require\":{\"php\":\"^8.2\",\"laravel/framework\":\"^11.0\"}}");
        write("ProjectSettings/ProjectVersion.txt", "m_EditorVersion: 2022.3.10f1\n");
        write("CMakeLists.txt", "cmake_minimum_required(VERSION 3.20)\n");
        Detection d = detector.detect(dir, List.of("requirements.txt", "app/App.csproj", "composer.json",
                "ProjectSettings/ProjectVersion.txt", "CMakeLists.txt"));
        assertEquals("4.2.1", stack(d, "FRAMEWORK", "Django").version());
        assertEquals("2.31", dep(d, "requests").version());
        assertEquals("PyPI", dep(d, "django").ecosystem());
        assertNotNull(stack(d, "DATABASE", "PostgreSQL"));
        assertEquals("8.0", stack(d, "RUNTIME", ".NET").version());
        assertEquals("13.0.3", dep(d, "Newtonsoft.Json").version());
        assertEquals("NuGet", dep(d, "Newtonsoft.Json").ecosystem());
        assertEquals("11.0", stack(d, "FRAMEWORK", "Laravel").version());
        assertEquals("Packagist", dep(d, "laravel/framework").ecosystem());
        assertEquals("2022.3.10f1", stack(d, "FRAMEWORK", "Unity").version());
        assertEquals("3.20", stack(d, "BUILD", "CMake").version());
    }

    @Test
    void detectsCicd() throws Exception {
        write("Dockerfile", "FROM eclipse-temurin:21\n");
        write("infra/db/Dockerfile.dev", "FROM postgres\n");
        write("docker-compose.yml", "services: {}\n");
        write(".github/workflows/ci.yml", "on: push\n");
        write(".gitlab-ci.yml", "stages: []\n");
        write("Jenkinsfile", "pipeline {}\n");
        write("scripts/deploy.sh", "#!/bin/sh\necho Deploy\n");
        write("scripts/other.sh", "#!/bin/sh\necho hello\n");
        Detection d = detector.detect(dir, List.of("Dockerfile", "infra/db/Dockerfile.dev", "docker-compose.yml",
                ".github/workflows/ci.yml", ".gitlab-ci.yml", "Jenkinsfile", "scripts/deploy.sh", "scripts/other.sh"));
        List<StackItem> cicd = d.stack().stream().filter(s -> s.kind().equals("CICD")).toList();
        assertEquals(7, cicd.size());
        assertEquals(2, cicd.stream().filter(s -> s.name().equals("Docker")).count());
        for (String n : List.of("Docker Compose", "GitHub Actions", "GitLab CI", "Jenkins", "Script de déploiement")) {
            assertTrue(cicd.stream().anyMatch(s -> s.name().equals(n)), n);
        }
        assertTrue(cicd.stream().noneMatch(s -> "scripts/other.sh".equals(s.sourceFile())));
    }
}

/*
 * Copyright 2026 LucasTHCR
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package de.empireblocks.updaterapi.provider;

import de.empireblocks.updaterapi.UpdateProvider;
import de.empireblocks.updaterapi.UpdateVersion;

import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.util.Set;
import org.w3c.dom.Document;
import org.w3c.dom.NodeList;

/**
 * Determines the newest version of an artifact in a Maven repository from its
 * {@code maven-metadata.xml} and builds the direct download URL to the
 * matching jar from it.
 *
 * No hash - Maven repositories typically serve checksums as separate
 * {@code .sha1}/{@code .md5} files next to the artifact, not inside the
 * metadata; deliberately not wiring that in keeps the provider simple. Anyone
 * needing the checksum can fetch it from the {@code .sha1} URL (artifact URL
 * plus ".sha1") themselves.
 *
 * Maven has no notion of "release"/"beta" classification, so this provider
 * ignores {@code acceptedTypes} and simply returns the newest version listed
 * in the metadata.
 */
public final class MavenProvider implements UpdateProvider {

    private final String repoBaseUrl; // e.g. "https://repo.example.com/releases"
    private final String groupId;     // e.g. "de.empireblocks"
    private final String artifactId;  // e.g. "updater-api"
    private final String classifier;  // optional, e.g. "shaded"; may be null
    private final String userAgent;

    public MavenProvider(String repoBaseUrl, String groupId, String artifactId, String userAgent) {
        this(repoBaseUrl, groupId, artifactId, null, userAgent);
    }

    public MavenProvider(String repoBaseUrl, String groupId, String artifactId, String classifier, String userAgent) {
        this.repoBaseUrl = repoBaseUrl.endsWith("/") ? repoBaseUrl.substring(0, repoBaseUrl.length() - 1) : repoBaseUrl;
        this.groupId = groupId;
        this.artifactId = artifactId;
        this.classifier = classifier;
        this.userAgent = userAgent;
    }

    @Override
    public String name() {
        return "Maven";
    }

    @Override
    public UpdateVersion fetchLatest(String minecraftVersion, Set<String> acceptedTypes) throws Exception {
        String groupPath = groupId.replace('.', '/');
        String metadataUrl = repoBaseUrl + "/" + groupPath + "/" + artifactId + "/maven-metadata.xml";

        Document doc = fetchXml(metadataUrl);

        String latest = firstText(doc, "release");
        if (latest == null) latest = firstText(doc, "latest");
        if (latest == null) {
            // Fallback: last <version> element inside <versions>
            NodeList versions = doc.getElementsByTagName("version");
            if (versions.getLength() == 0) return null;
            latest = versions.item(versions.getLength() - 1).getTextContent();
        }
        if (latest == null || latest.isBlank()) return null;

        String suffix = classifier != null && !classifier.isBlank() ? "-" + classifier : "";
        String fileName = artifactId + "-" + latest + suffix + ".jar";
        String downloadUrl = repoBaseUrl + "/" + groupPath + "/" + artifactId + "/" + latest + "/" + fileName;

        long size = headContentLength(downloadUrl);

        return new UpdateVersion(latest, fileName, downloadUrl, size, name());
    }

    private Document fetchXml(String url) throws Exception {
        URI uri = URI.create(url);
        if (!"https".equalsIgnoreCase(uri.getScheme())) {
            throw new IllegalStateException("only https is allowed, got: " + uri.getScheme());
        }
        HttpURLConnection conn = (HttpURLConnection) uri.toURL().openConnection();
        try {
            conn.setRequestMethod("GET");
            conn.setRequestProperty("User-Agent", userAgent);
            conn.setConnectTimeout(5000);
            conn.setReadTimeout(10000);
            if (conn.getResponseCode() != 200) {
                throw new IllegalStateException(url + " responded with HTTP " + conn.getResponseCode());
            }
            try (InputStream in = conn.getInputStream()) {
                return safeDocumentBuilder().parse(in);
            }
        } finally {
            conn.disconnect();
        }
    }

    /**
     * Parsing XML from a foreign server without turning DTDs off is an XXE
     * hole: a malicious or compromised repository could use a doctype
     * declaration to have local files read out, or send the parser into an
     * entity expansion. A {@code maven-metadata.xml} needs none of that, so
     * all of it is refused outright.
     */
    private static DocumentBuilder safeDocumentBuilder() throws Exception {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
        factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
        factory.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false);
        factory.setXIncludeAware(false);
        factory.setExpandEntityReferences(false);
        return factory.newDocumentBuilder();
    }

    /** HEAD request just to learn the file size; failures here are not fatal. */
    private long headContentLength(String url) {
        try {
            HttpURLConnection conn = (HttpURLConnection) URI.create(url).toURL().openConnection();
            try {
                conn.setRequestMethod("HEAD");
                conn.setRequestProperty("User-Agent", userAgent);
                conn.setConnectTimeout(5000);
                conn.setReadTimeout(5000);
                if (conn.getResponseCode() == 200) return conn.getContentLengthLong();
            } finally {
                conn.disconnect();
            }
        } catch (Exception ignored) {
            // the size is informative only, not security-critical
        }
        return -1L;
    }

    private static String firstText(Document doc, String tag) {
        NodeList nl = doc.getElementsByTagName(tag);
        if (nl.getLength() == 0) return null;
        String text = nl.item(0).getTextContent();
        return text == null || text.isBlank() ? null : text.trim();
    }
}

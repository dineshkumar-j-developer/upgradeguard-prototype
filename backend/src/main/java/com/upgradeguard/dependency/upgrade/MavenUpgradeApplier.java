package com.upgradeguard.dependency.upgrade;

import com.upgradeguard.dependency.discovery.BuildFileContent;
import com.upgradeguard.dependency.discovery.BuildTool;
import com.upgradeguard.dependency.discovery.DependencyFileRole;
import org.springframework.stereotype.Component;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;
import org.xml.sax.InputSource;
import org.xml.sax.SAXException;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import javax.xml.transform.OutputKeys;
import javax.xml.transform.Transformer;
import javax.xml.transform.TransformerException;
import javax.xml.transform.TransformerFactory;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamResult;
import java.io.IOException;
import java.io.StringReader;
import java.io.StringWriter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Safely applies a proposed Maven dependency upgrade to an isolated in-memory
 * copy of the repository's POM files using targeted XML DOM updates.
 *
 * <p>Never performs global string replacement and never mutates original files.
 * Determines declaration level (direct dependency, active profile dependency,
 * {@code dependencyManagement}, parent POM, property, or imported BOM) and
 * records every modification for reproducibility.
 */
@Component
public class MavenUpgradeApplier {

    private static final Pattern SINGLE_PROPERTY_PATTERN =
            Pattern.compile("^\\$\\{([^}]+)}$");

    public UpgradeApplicationResult apply(
            List<BuildFileContent> originalBuildFiles,
            UpgradeProposal proposal,
            Set<String> activeProfileIds
    ) throws IOException {
        Objects.requireNonNull(originalBuildFiles, "originalBuildFiles must not be null");
        Objects.requireNonNull(proposal, "proposal must not be null");
        Set<String> activeProfiles = activeProfileIds == null ? Set.of() : activeProfileIds;

        // Parse all Maven POMs into mutable DOM documents keyed by original index.
        List<BuildFileContent> workingFiles = new ArrayList<>(originalBuildFiles);
        Map<Integer, Document> parsedDocs = new LinkedHashMap<>();
        Map<Integer, String> sourceFiles = new LinkedHashMap<>();
        Map<Integer, String> parentPaths = new LinkedHashMap<>();
        Map<String, Integer> indexByPath = new LinkedHashMap<>();

        for (int i = 0; i < workingFiles.size(); i++) {
            BuildFileContent file = workingFiles.get(i);
            if (file.buildTool() != BuildTool.MAVEN || !isPomFile(file.filePath())) {
                continue;
            }
            String normalizedPath = normalizePath(file.filePath());
            Document doc = parseXml(file.content(), normalizedPath);
            parsedDocs.put(i, doc);
            sourceFiles.put(i, normalizedPath);
            indexByPath.put(normalizedPath, i);
        }

        // Resolve local parent links via <parent><relativePath> (default ../pom.xml).
        for (Map.Entry<Integer, Document> entry : parsedDocs.entrySet()) {
            int idx = entry.getKey();
            String childPath = sourceFiles.get(idx);
            String resolvedParent = resolveLocalParentPath(entry.getValue().getDocumentElement(), childPath);
            if (resolvedParent != null && indexByPath.containsKey(resolvedParent)) {
                parentPaths.put(idx, resolvedParent);
            }
        }

        List<AppliedUpgradeModification> modifications = new ArrayList<>();
        List<String> notes = new ArrayList<>();
        Set<Integer> dirtyIndices = new java.util.LinkedHashSet<>();
        boolean matchedLocalDeclaration = false;

        // Pass 1: Update matching declarations in direct, profile, and dependencyManagement sections.
        for (Map.Entry<Integer, Document> entry : parsedDocs.entrySet()) {
            int idx = entry.getKey();
            Document doc = entry.getValue();
            Element root = doc.getDocumentElement();
            String sourceFile = sourceFiles.get(idx);
            boolean isParentPom = isReferencedAsParent(sourceFile, parentPaths);

            // Direct <dependencies>
            Element directDeps = getDirectChild(root, "dependencies");
            if (directDeps != null) {
                if (updateDependenciesElement(
                        directDeps,
                        proposal,
                        sourceFile,
                        isParentPom ? UpgradeOriginType.PARENT_POM : UpgradeOriginType.DIRECT_DEPENDENCY,
                        "dependencies",
                        idx,
                        parsedDocs,
                        sourceFiles,
                        parentPaths,
                        indexByPath,
                        activeProfiles,
                        dirtyIndices,
                        modifications
                )) {
                    matchedLocalDeclaration = true;
                }
            }

            // Direct <dependencyManagement>/<dependencies>
            Element depMgmt = getDirectChild(root, "dependencyManagement");
            if (depMgmt != null) {
                Element mgmtDeps = getDirectChild(depMgmt, "dependencies");
                if (mgmtDeps != null) {
                    if (updateDependenciesElement(
                            mgmtDeps,
                            proposal,
                            sourceFile,
                            isParentPom ? UpgradeOriginType.PARENT_POM : UpgradeOriginType.DEPENDENCY_MANAGEMENT,
                            "dependencyManagement/dependencies",
                            idx,
                            parsedDocs,
                            sourceFiles,
                            parentPaths,
                            indexByPath,
                            activeProfiles,
                            dirtyIndices,
                            modifications
                    )) {
                        matchedLocalDeclaration = true;
                    }
                }
            }

            // Active profiles' <dependencies> and <dependencyManagement>
            Element profilesEl = getDirectChild(root, "profiles");
            if (profilesEl != null) {
                for (Element profileEl : getDirectChildren(profilesEl, "profile")) {
                    String profileId = getChildText(profileEl, "id");
                    if (profileId == null || !activeProfiles.contains(profileId)) {
                        continue;
                    }
                    Element pDeps = getDirectChild(profileEl, "dependencies");
                    if (pDeps != null) {
                        if (updateDependenciesElement(
                                pDeps,
                                proposal,
                                sourceFile,
                                UpgradeOriginType.PROFILE_DEPENDENCY,
                                "profiles/profile[" + profileId + "]/dependencies",
                                idx,
                                parsedDocs,
                                sourceFiles,
                                parentPaths,
                                indexByPath,
                                activeProfiles,
                                dirtyIndices,
                                modifications
                        )) {
                            matchedLocalDeclaration = true;
                        }
                    }

                    Element pDepMgmt = getDirectChild(profileEl, "dependencyManagement");
                    if (pDepMgmt != null) {
                        Element pMgmtDeps = getDirectChild(pDepMgmt, "dependencies");
                        if (pMgmtDeps != null) {
                            if (updateDependenciesElement(
                                    pMgmtDeps,
                                    proposal,
                                    sourceFile,
                                    UpgradeOriginType.PROFILE_DEPENDENCY_MANAGEMENT,
                                    "profiles/profile[" + profileId + "]/dependencyManagement/dependencies",
                                    idx,
                                    parsedDocs,
                                    sourceFiles,
                                    parentPaths,
                                    indexByPath,
                                    activeProfiles,
                                    dirtyIndices,
                                    modifications
                            )) {
                                matchedLocalDeclaration = true;
                            }
                        }
                    }
                }
            }
        }

        // Pass 2: If no local POM explicitly declared a version (e.g., transitive dep or
        // BOM-managed library), add a targeted <dependencyManagement> override on the root POM.
        if (!matchedLocalDeclaration && !parsedDocs.isEmpty()) {
            boolean hasImportedBom = hasAnyImportedBom(parsedDocs, activeProfiles);
            int targetIdx = selectOverrideTargetIndex(workingFiles, parsedDocs);
            Document targetDoc = parsedDocs.get(targetIdx);
            String targetFile = sourceFiles.get(targetIdx);

            addDependencyManagementOverride(targetDoc, proposal);
            dirtyIndices.add(targetIdx);

            UpgradeOriginType originType = hasImportedBom
                    ? UpgradeOriginType.IMPORTED_BOM
                    : UpgradeOriginType.DEPENDENCY_MANAGEMENT_OVERRIDE;
            String note = hasImportedBom
                    ? "No direct/managed version declaration found locally; imported BOM detected. "
                    + "Added targeted <dependencyManagement> override in " + targetFile + "."
                    : "No direct/managed version declaration found locally (likely transitive). "
                    + "Added targeted <dependencyManagement> override in " + targetFile + ".";

            modifications.add(new AppliedUpgradeModification(
                    targetFile,
                    originType,
                    "dependencyManagement/dependencies (added override)",
                    null,
                    proposal.currentVersion(),
                    proposal.proposedVersion(),
                    true,
                    note
            ));
            notes.add(note);
        }

        // Serialize only modified DOM documents back into new immutable BuildFileContent records.
        int appliedCount = 0;
        for (AppliedUpgradeModification mod : modifications) {
            if (mod.applied()) {
                appliedCount++;
            }
        }

        for (int idx : dirtyIndices) {
            BuildFileContent original = workingFiles.get(idx);
            String updatedXml = serializeXml(parsedDocs.get(idx));
            workingFiles.set(idx, new BuildFileContent(
                    original.fileName(),
                    original.filePath(),
                    original.buildTool(),
                    original.role(),
                    updatedXml
            ));
        }

        if (modifications.isEmpty()) {
            notes.add("No Maven POM files were available to apply proposal "
                    + proposal.groupId() + ":" + proposal.artifactId() + " -> " + proposal.proposedVersion());
        }

        return new UpgradeApplicationResult(workingFiles, modifications, appliedCount, notes);
    }

    private boolean updateDependenciesElement(
            Element dependenciesElement,
            UpgradeProposal proposal,
            String sourceFile,
            UpgradeOriginType defaultOriginType,
            String locationPrefix,
            int pomIndex,
            Map<Integer, Document> parsedDocs,
            Map<Integer, String> sourceFiles,
            Map<Integer, String> parentPaths,
            Map<String, Integer> indexByPath,
            Set<String> activeProfiles,
            Set<Integer> dirtyIndices,
            List<AppliedUpgradeModification> modifications
    ) {
        boolean updatedAny = false;
        for (Element depEl : getDirectChildren(dependenciesElement, "dependency")) {
            if (!matchesProposal(depEl, proposal)) {
                continue;
            }

            Element versionEl = getDirectChild(depEl, "version");
            if (versionEl == null) {
                // Version is inherited from dependencyManagement / parent / BOM; skip direct edit.
                continue;
            }

            String rawVersion = versionEl.getTextContent() == null ? "" : versionEl.getTextContent().trim();
            if (rawVersion.isEmpty()) {
                continue;
            }

            Matcher matcher = SINGLE_PROPERTY_PATTERN.matcher(rawVersion);
            if (matcher.matches()) {
                String propertyName = matcher.group(1);
                boolean propertyUpdated = updatePropertyInHierarchy(
                        pomIndex,
                        propertyName,
                        proposal.proposedVersion(),
                        parsedDocs,
                        sourceFiles,
                        parentPaths,
                        indexByPath,
                        activeProfiles,
                        dirtyIndices,
                        modifications
                );
                if (propertyUpdated) {
                    updatedAny = true;
                    continue;
                }
                // Property is defined outside local POMs (e.g., remote parent or -D prop):
                // replace only this dependency's <version> element explicitly.
                versionEl.setTextContent(proposal.proposedVersion());
                dirtyIndices.add(pomIndex);
                modifications.add(new AppliedUpgradeModification(
                        sourceFile,
                        defaultOriginType,
                        locationPrefix + "/" + proposal.groupId() + ":" + proposal.artifactId(),
                        propertyName,
                        rawVersion,
                        proposal.proposedVersion(),
                        true,
                        "Property ${" + propertyName + "} not defined in local POM hierarchy; "
                                + "replaced dependency version element directly."
                ));
                updatedAny = true;
            } else {
                versionEl.setTextContent(proposal.proposedVersion());
                dirtyIndices.add(pomIndex);
                modifications.add(new AppliedUpgradeModification(
                        sourceFile,
                        defaultOriginType,
                        locationPrefix + "/" + proposal.groupId() + ":" + proposal.artifactId(),
                        null,
                        rawVersion,
                        proposal.proposedVersion(),
                        true,
                        "Updated explicit version declaration."
                ));
                updatedAny = true;
            }
        }
        return updatedAny;
    }

    private boolean updatePropertyInHierarchy(
            int startIndex,
            String propertyName,
            String newValue,
            Map<Integer, Document> parsedDocs,
            Map<Integer, String> sourceFiles,
            Map<Integer, String> parentPaths,
            Map<String, Integer> indexByPath,
            Set<String> activeProfiles,
            Set<Integer> dirtyIndices,
            List<AppliedUpgradeModification> modifications
    ) {
        Integer currentIndex = startIndex;
        Set<Integer> visited = new java.util.HashSet<>();

        while (currentIndex != null && visited.add(currentIndex)) {
            Document doc = parsedDocs.get(currentIndex);
            Element root = doc.getDocumentElement();
            String sourceFile = sourceFiles.get(currentIndex);

            // Check active profile properties first (they override POM <properties> in Maven).
            Element profilesEl = getDirectChild(root, "profiles");
            if (profilesEl != null) {
                for (Element profileEl : getDirectChildren(profilesEl, "profile")) {
                    String profileId = getChildText(profileEl, "id");
                    if (profileId == null || !activeProfiles.contains(profileId)) {
                        continue;
                    }
                    Element pProps = getDirectChild(profileEl, "properties");
                    Element propEl = pProps == null ? null : getDirectChild(pProps, propertyName);
                    if (propEl != null) {
                        String oldVal = propEl.getTextContent().trim();
                        if (!oldVal.equals(newValue)) {
                            propEl.setTextContent(newValue);
                            dirtyIndices.add(currentIndex);
                        }
                        modifications.add(new AppliedUpgradeModification(
                                sourceFile,
                                UpgradeOriginType.PROPERTY,
                                "profiles/profile[" + profileId + "]/properties/" + propertyName,
                                propertyName,
                                oldVal,
                                newValue,
                                true,
                                "Updated property inside active profile '" + profileId + "'."
                        ));
                        return true;
                    }
                }
            }

            Element propsEl = getDirectChild(root, "properties");
            Element propEl = propsEl == null ? null : getDirectChild(propsEl, propertyName);
            if (propEl != null) {
                String oldVal = propEl.getTextContent().trim();
                if (!oldVal.equals(newValue)) {
                    propEl.setTextContent(newValue);
                    dirtyIndices.add(currentIndex);
                }
                UpgradeOriginType originType = (currentIndex != startIndex)
                        ? UpgradeOriginType.PARENT_POM
                        : UpgradeOriginType.PROPERTY;
                modifications.add(new AppliedUpgradeModification(
                        sourceFile,
                        originType,
                        "properties/" + propertyName,
                        propertyName,
                        oldVal,
                        newValue,
                        true,
                        currentIndex != startIndex
                                ? "Updated inherited property in parent POM."
                                : "Updated property in declaring POM."
                ));
                return true;
            }

            String parentPath = parentPaths.get(currentIndex);
            currentIndex = parentPath == null ? null : indexByPath.get(parentPath);
        }

        return false;
    }

    private void addDependencyManagementOverride(Document doc, UpgradeProposal proposal) {
        Element root = doc.getDocumentElement();
        String namespace = root.getNamespaceURI();

        Element depMgmt = getDirectChild(root, "dependencyManagement");
        if (depMgmt == null) {
            depMgmt = createElement(doc, namespace, "dependencyManagement");
            root.appendChild(depMgmt);
        }

        Element deps = getDirectChild(depMgmt, "dependencies");
        if (deps == null) {
            deps = createElement(doc, namespace, "dependencies");
            depMgmt.appendChild(deps);
        }

        Element dep = createElement(doc, namespace, "dependency");
        appendTextElement(doc, dep, namespace, "groupId", proposal.groupId());
        appendTextElement(doc, dep, namespace, "artifactId", proposal.artifactId());
        appendTextElement(doc, dep, namespace, "version", proposal.proposedVersion());
        if (!"jar".equals(proposal.type())) {
            appendTextElement(doc, dep, namespace, "type", proposal.type());
        }
        if (!proposal.classifier().isEmpty()) {
            appendTextElement(doc, dep, namespace, "classifier", proposal.classifier());
        }

        // Insert override at the top so it precedes imported BOM entries.
        Node firstChild = deps.getFirstChild();
        if (firstChild != null) {
            deps.insertBefore(dep, firstChild);
        } else {
            deps.appendChild(dep);
        }
    }

    private boolean matchesProposal(Element depEl, UpgradeProposal proposal) {
        String g = getChildText(depEl, "groupId");
        String a = getChildText(depEl, "artifactId");
        String t = getChildText(depEl, "type");
        String c = getChildText(depEl, "classifier");

        String normalizedType = (t == null || t.isBlank()) ? "jar" : t.trim();
        String normalizedClassifier = c == null ? "" : c.trim();

        return proposal.groupId().equals(g)
                && proposal.artifactId().equals(a)
                && proposal.type().equals(normalizedType)
                && proposal.classifier().equals(normalizedClassifier);
    }

    private boolean hasAnyImportedBom(
            Map<Integer, Document> parsedDocs,
            Set<String> activeProfiles
    ) {
        for (Document doc : parsedDocs.values()) {
            Element root = doc.getDocumentElement();
            if (containsImportedBom(getDirectChild(root, "dependencyManagement"))) {
                return true;
            }
            Element profilesEl = getDirectChild(root, "profiles");
            if (profilesEl != null) {
                for (Element profileEl : getDirectChildren(profilesEl, "profile")) {
                    String profileId = getChildText(profileEl, "id");
                    if (profileId != null && activeProfiles.contains(profileId)
                            && containsImportedBom(getDirectChild(profileEl, "dependencyManagement"))) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private boolean containsImportedBom(Element depMgmt) {
        if (depMgmt == null) {
            return false;
        }
        Element deps = getDirectChild(depMgmt, "dependencies");
        if (deps == null) {
            return false;
        }
        for (Element depEl : getDirectChildren(deps, "dependency")) {
            if ("pom".equals(getChildText(depEl, "type"))
                    && "import".equals(getChildText(depEl, "scope"))) {
                return true;
            }
        }
        return false;
    }

    private int selectOverrideTargetIndex(
            List<BuildFileContent> files,
            Map<Integer, Document> parsedDocs
    ) {
        for (int idx : parsedDocs.keySet()) {
            if (files.get(idx).role() == DependencyFileRole.ROOT_BUILD) {
                return idx;
            }
        }
        return parsedDocs.keySet().iterator().next();
    }

    private boolean isReferencedAsParent(String path, Map<Integer, String> parentPaths) {
        return parentPaths.values().contains(path);
    }

    private String resolveLocalParentPath(Element root, String childPath) {
        Element parentEl = getDirectChild(root, "parent");
        if (parentEl == null) {
            return null;
        }
        Element relPathEl = getDirectChild(parentEl, "relativePath");
        String relPath;
        if (relPathEl == null) {
            relPath = "../pom.xml";
        } else {
            String text = relPathEl.getTextContent() == null ? "" : relPathEl.getTextContent().trim();
            if (text.isEmpty()) {
                return null;
            }
            relPath = text;
        }

        java.nio.file.Path childDir = java.nio.file.Path.of(childPath).normalize().getParent();
        java.nio.file.Path baseDir = childDir == null ? java.nio.file.Path.of("") : childDir;
        java.nio.file.Path candidate = baseDir.resolve(relPath).normalize();
        if (candidate.startsWith("..") || candidate.isAbsolute()) {
            return null;
        }
        String candidateStr = candidate.toString().replace('\\', '/');
        if (!candidateStr.endsWith("pom.xml")) {
            candidateStr = candidateStr + "/pom.xml";
        }
        return candidateStr;
    }

    private boolean isPomFile(String path) {
        if (path == null || path.isBlank()) {
            return false;
        }
        String normalized = normalizePath(path);
        return "pom.xml".equals(normalized) || normalized.endsWith("/pom.xml");
    }

    private String normalizePath(String path) {
        return java.nio.file.Path.of(path).normalize().toString().replace('\\', '/');
    }

    private Document parseXml(String xml, String sourceFile) throws IOException {
        try {
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            factory.setNamespaceAware(true);
            factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
            factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
            factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
            factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
            factory.setXIncludeAware(false);
            factory.setExpandEntityReferences(false);

            DocumentBuilder builder = factory.newDocumentBuilder();
            return builder.parse(new InputSource(new StringReader(xml)));
        } catch (ParserConfigurationException | SAXException e) {
            throw new IOException("Unable to parse Maven POM for upgrade simulation: " + sourceFile, e);
        }
    }

    private String serializeXml(Document document) throws IOException {
        try {
            TransformerFactory factory = TransformerFactory.newInstance();
            factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
            factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_STYLESHEET, "");

            Transformer transformer = factory.newTransformer();
            transformer.setOutputProperty(OutputKeys.INDENT, "no");
            transformer.setOutputProperty(OutputKeys.OMIT_XML_DECLARATION, "no");
            StringWriter writer = new StringWriter();
            transformer.transform(new DOMSource(document), new StreamResult(writer));
            return writer.toString();
        } catch (TransformerException e) {
            throw new IOException("Unable to serialize modified Maven POM XML", e);
        }
    }

    private Element createElement(Document doc, String namespace, String localName) {
        return namespace == null ? doc.createElement(localName) : doc.createElementNS(namespace, localName);
    }

    private void appendTextElement(Document doc, Element parent, String namespace, String name, String value) {
        Element el = createElement(doc, namespace, name);
        el.setTextContent(value);
        parent.appendChild(el);
    }

    private Element getDirectChild(Element parent, String localName) {
        NodeList children = parent.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            Node node = children.item(i);
            if (node instanceof Element el && localName.equals(elementLocalName(el))) {
                return el;
            }
        }
        return null;
    }

    private List<Element> getDirectChildren(Element parent, String localName) {
        List<Element> matches = new ArrayList<>();
        NodeList children = parent.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            Node node = children.item(i);
            if (node instanceof Element el && localName.equals(elementLocalName(el))) {
                matches.add(el);
            }
        }
        return matches;
    }

    private String getChildText(Element parent, String localName) {
        Element child = getDirectChild(parent, localName);
        if (child == null || child.getTextContent() == null) {
            return null;
        }
        String trimmed = child.getTextContent().trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private String elementLocalName(Element element) {
        return element.getLocalName() != null ? element.getLocalName() : element.getTagName();
    }
}

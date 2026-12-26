package io.github.justedlev.spawnkeeper.download;

import io.github.justedlev.spawnkeeper.UserException;
import io.github.justedlev.spawnkeeper.files.ForgeFiles;
import io.github.justedlev.spawnkeeper.server.LaunchCommand;
import org.w3c.dom.Document;
import org.w3c.dom.NodeList;
import org.xml.sax.SAXException;

import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.lang.module.ModuleDescriptor;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.stream.IntStream;

/**
 * Finds the installers of Forge or NeoForge in a Maven repository, and runs them. An installer downloads Minecraft and
 * the libraries by itself, and creates the run scripts that {@link ForgeFiles} reads.
 */
final class MavenInstallers {

    /**
     * Compares the numbers in a version. A beta version comes before the stable one with the same numbers. The parser
     * is meant for modules, but accepts every version of this form.
     */
    static final Comparator<String> BY_NUMBER = Comparator.comparing(ModuleDescriptor.Version::parse);

    private final Downloader downloader;
    private final URI folder;
    private final String artifact;

    /** @param group the group of the artifact as a path, such as {@code net/minecraftforge} */
    MavenInstallers(Downloader downloader, URI repository, String group, String artifact) {
        this.downloader = downloader;
        this.folder = repository.resolve(group + "/" + artifact + "/");
        this.artifact = artifact;
    }

    /** Returns all versions of the artifact in the order of the repository, which can be any. */
    List<String> versions() throws IOException, InterruptedException, UserException {
        NodeList versions = parse(downloader.content(folder.resolve("maven-metadata.xml")))
                .getElementsByTagName("version");
        return IntStream.range(0, versions.getLength())
                .mapToObj(index -> versions.item(index).getTextContent().trim())
                .toList();
    }

    private static Document parse(byte[] xml) throws IOException {
        try {
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            // Without a document type, the file cannot refer to other files or addresses.
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            return factory.newDocumentBuilder().parse(new ByteArrayInputStream(xml));
        } catch (SAXException e) {
            throw new IOException(e);
        } catch (ParserConfigurationException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Returns the address of the installer for a version. */
    URI installer(String version) {
        String encoded = Downloader.encode(version);
        return folder.resolve(encoded + "/" + artifact + "-" + encoded + "-installer.jar");
    }

    /**
     * Downloads an installer, checks it, and runs it in the given directory, which must be empty or missing. If this
     * fails or the thread is interrupted, the installer is stopped and the directory is as before.
     *
     * @param javaVersion major Java version the server needs, or 0 if unknown
     * @return the run script that starts the server on this system
     */
    Path install(URI installer, Path directory, int javaVersion, ServerSource.Progress progress)
            throws IOException, InterruptedException, UserException {
        // The installer also runs programs that can need the same Java as the server.
        int current = Runtime.version().feature();
        if (javaVersion > current) {
            throw new UserException("error.install.java", javaVersion, current);
        }
        return Installation.create(directory, installation -> {
            String checksum = new String(downloader.content(URI.create(installer + ".sha256")),
                    StandardCharsets.UTF_8).trim();
            downloader.file(installer, installation.installer(), 0, Downloader.checksum("SHA-256", checksum), progress);
            progress.installing();
            return installation.run(List.of("--installServer"),
                    () -> ForgeFiles.installedServer(directory, LaunchCommand.isWindows()));
        });
    }

}

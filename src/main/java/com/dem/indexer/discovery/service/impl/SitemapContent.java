package com.dem.indexer.discovery.service.impl;

import com.dem.indexer.db.repo.model.SitemapKind;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.zip.GZIPInputStream;
import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;

final class SitemapContent {

    static final String SITEMAP_NAMESPACE = "http://www.sitemaps.org/schemas/sitemap/0.9";

    private static final Set<String> URL_SCHEMES = Set.of("http", "https");
    private static final XMLInputFactory XML_INPUT_FACTORY = secureXmlInputFactory();

    private SitemapContent() {}

    static boolean isGzip(byte[] bytes) {
        return bytes.length >= 2 && bytes[0] == (byte) 0x1F && bytes[1] == (byte) 0x8B;
    }

    static byte[] decompressPrefix(byte[] gzipBytes, int maxBytes) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        try (InputStream in = new GZIPInputStream(new ByteArrayInputStream(gzipBytes))) {
            int read;
            while (out.size() < maxBytes
                    && (read = in.read(buffer, 0, Math.min(buffer.length, maxBytes - out.size()))) != -1) {
                out.write(buffer, 0, read);
            }
        } catch (IOException e) {
            return out.toByteArray();
        }
        return out.toByteArray();
    }

    static Optional<SitemapKind> detectKind(byte[] content) {
        int offset = HtmlSignature.firstContentOffset(content);
        if (offset < content.length && content[offset] == '<') {
            return xmlKind(content, offset);
        }
        return isTextList(content) ? Optional.of(SitemapKind.TEXT) : Optional.empty();
    }

    private static Optional<SitemapKind> xmlKind(byte[] content, int offset) {
        XMLStreamReader reader = null;
        try {
            reader = XML_INPUT_FACTORY.createXMLStreamReader(
                    new ByteArrayInputStream(content, offset, content.length - offset));
            while (reader.hasNext()) {
                if (reader.next() == XMLStreamConstants.START_ELEMENT) {
                    return SITEMAP_NAMESPACE.equals(reader.getNamespaceURI())
                            ? rootKind(reader.getLocalName())
                            : Optional.empty();
                }
            }
            return Optional.empty();
        } catch (XMLStreamException | RuntimeException e) {
            return Optional.empty();
        } finally {
            close(reader);
        }
    }

    private static Optional<SitemapKind> rootKind(String localName) {
        return switch (localName) {
            case "urlset" -> Optional.of(SitemapKind.URLSET);
            case "sitemapindex" -> Optional.of(SitemapKind.SITEMAPINDEX);
            default -> Optional.empty();
        };
    }

    private static boolean isTextList(byte[] content) {
        if (HtmlSignature.startsLikeHtml(content)) {
            return false;
        }
        int offset = HtmlSignature.firstContentOffset(content);
        String text = new String(content, offset, content.length - offset, StandardCharsets.UTF_8);
        String firstLine = text.lines()
                .map(String::strip)
                .filter(line -> !line.isEmpty())
                .findFirst()
                .orElse("");
        return isAbsoluteHttpUrl(firstLine);
    }

    private static boolean isAbsoluteHttpUrl(String value) {
        try {
            URI uri = new URI(value);
            return uri.getScheme() != null
                    && URL_SCHEMES.contains(uri.getScheme().toLowerCase(Locale.ROOT))
                    && uri.getHost() != null;
        } catch (URISyntaxException e) {
            return false;
        }
    }

    private static XMLInputFactory secureXmlInputFactory() {
        XMLInputFactory factory = XMLInputFactory.newFactory();
        factory.setProperty(XMLInputFactory.SUPPORT_DTD, false);
        factory.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false);
        factory.setProperty(XMLInputFactory.IS_NAMESPACE_AWARE, true);
        return factory;
    }

    private static void close(XMLStreamReader reader) {
        if (reader == null) {
            return;
        }
        try {
            reader.close();
        } catch (XMLStreamException ignored) {
        }
    }
}

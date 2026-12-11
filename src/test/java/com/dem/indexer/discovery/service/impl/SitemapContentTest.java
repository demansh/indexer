package com.dem.indexer.discovery.service.impl;

import static org.assertj.core.api.Assertions.assertThat;

import com.dem.indexer.db.repo.model.SitemapKind;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

class SitemapContentTest {

    private static final String URLSET_START =
            "<urlset xmlns=\"http://www.sitemaps.org/schemas/sitemap/0.9\"><url><loc>https://a.test/</loc>";

    @Test
    void detectsUrlsetAfterBomPrologAndComment() {
        // GIVEN a urlset with a BOM, an XML prolog and a comment, cut before its end
        byte[] content = bytes("﻿\n<?xml version=\"1.0\"?>\n<!-- generated -->\n" + URLSET_START);

        // WHEN the kind is detected
        // THEN it is a urlset
        assertThat(SitemapContent.detectKind(content)).contains(SitemapKind.URLSET);
    }

    @Test
    void rejectsSitemapRootOutsideTheSitemapNamespace() {
        // GIVEN a urlset root without the sitemaps.org namespace
        byte[] content = bytes("<urlset><url><loc>https://a.test/</loc></url></urlset>");

        // WHEN the kind is detected
        // THEN it is rejected
        assertThat(SitemapContent.detectKind(content)).isEmpty();
    }

    @Test
    void doesNotResolveEntities() {
        // GIVEN a document declaring an external entity
        byte[] content = bytes("<?xml version=\"1.0\"?><!DOCTYPE x [<!ENTITY e SYSTEM \"file:///etc/passwd\">]>"
                + "<urlset xmlns=\"http://www.sitemaps.org/schemas/sitemap/0.9\">&e;</urlset>");

        // WHEN the kind is detected
        // THEN the root is read without resolving the entity
        assertThat(SitemapContent.detectKind(content)).contains(SitemapKind.URLSET);
    }

    @Test
    void detectsTextListByFirstNonEmptyLine() {
        // GIVEN a text list with leading blank lines, and a text file starting with a comment
        // WHEN the kind is detected
        // THEN only the list whose first line is an absolute http(s) URL is text
        assertThat(SitemapContent.detectKind(bytes("\n  \nhttps://a.test/page\n")))
                .contains(SitemapKind.TEXT);
        assertThat(SitemapContent.detectKind(bytes("# urls\nhttps://a.test/page\n")))
                .isEmpty();
        assertThat(SitemapContent.detectKind(bytes("ftp://a.test/page\n"))).isEmpty();
        assertThat(SitemapContent.detectKind(bytes(""))).isEmpty();
    }

    @Test
    void rejectsHtml() {
        // GIVEN an HTML page
        // WHEN the kind is detected
        // THEN it is rejected
        assertThat(SitemapContent.detectKind(bytes("<!DOCTYPE html><html><body>x</body></html>")))
                .isEmpty();
    }

    @Test
    void decompressesPrefixOfTruncatedGzip() {
        // GIVEN a gzip urlset of many entries cut in the middle
        String entries = IntStream.range(0, 5_000)
                .mapToObj(i -> "<url><loc>https://a.test/page-" + i + "</loc></url>")
                .collect(Collectors.joining());
        byte[] gzip = DefaultSitemapFinderServiceTest.gzip(URLSET_START + "</url>" + entries + "</urlset>");
        byte[] truncated = Arrays.copyOf(gzip, gzip.length / 2);

        // WHEN it is detected as gzip and its prefix decompressed
        byte[] content = SitemapContent.decompressPrefix(truncated, 64 * 1024);

        // THEN the readable prefix is a urlset
        assertThat(SitemapContent.isGzip(truncated)).isTrue();
        assertThat(SitemapContent.detectKind(content)).contains(SitemapKind.URLSET);
    }

    @Test
    void decompressesAtMostTheLimit() {
        // GIVEN a gzip of 100 KB of text
        byte[] gzip = DefaultSitemapFinderServiceTest.gzip("a".repeat(100 * 1024));

        // WHEN its prefix is decompressed with a 1 KB limit
        byte[] content = SitemapContent.decompressPrefix(gzip, 1024);

        // THEN exactly 1 KB is returned
        assertThat(content).hasSize(1024);
    }

    private static byte[] bytes(String text) {
        return text.getBytes(StandardCharsets.UTF_8);
    }
}

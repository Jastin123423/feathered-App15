package com.unera.social.data

import org.junit.Assert.*
import org.junit.Test

class LinkPreviewServiceTest {

    @Test
    fun extractFirstValidUrl_selectsFirstValidLinkAndStripsTrailingPunctuation() {
        val text = "Check this out: https://www.bbc.com/news/world-12345. Also see https://example.org/second!"
        assertEquals("https://www.bbc.com/news/world-12345", LinkPreviewService.extractFirstValidUrl(text))
    }

    @Test
    fun extractFirstValidUrl_supportsHttpAndSkipsUnsafeLocalLinks() {
        val text = "Ignore http://localhost:3000/admin and http://169.254.169.254/latest/meta-data then read http://blog.example.com/post(1)."
        assertEquals("http://blog.example.com/post(1)", LinkPreviewService.extractFirstValidUrl(text))
    }

    @Test
    fun isSafePublicHttpUrl_blocksSsrfTargetsAndUnsafeProtocols() {
        val blocked = listOf(
            "http://localhost/secret",
            "http://127.0.0.1/admin",
            "http://10.0.0.1/internal",
            "http://172.16.5.4/internal",
            "http://192.168.1.1/router",
            "http://169.254.169.254/latest/meta-data/",
            "http://[::1]/",
            "http://metadata.google.internal/computeMetadata/v1/",
            "http://user:pass@example.com/path",
            "http://example.com:8080/internal",
            "javascript:alert(1)",
            "file:///etc/passwd",
            "data:text/html,<h1>hi</h1>"
        )
        blocked.forEach { url ->
            assertFalse("Expected URL to be blocked: $url", LinkPreviewService.isSafePublicHttpUrl(url))
        }

        val allowed = listOf(
            "https://www.facebook.com/meta/posts/123456",
            "https://www.youtube.com/watch?v=dQw4w9WgXcQ",
            "https://youtu.be/dQw4w9WgXcQ",
            "https://www.bbc.com/news/technology",
            "http://example.com/blog/article"
        )
        allowed.forEach { url ->
            assertTrue("Expected URL to be allowed: $url", LinkPreviewService.isSafePublicHttpUrl(url))
        }
    }

    @Test
    fun parseMetadataFromHtml_facebookStyleOpenGraphPriority() {
        val html = """
            <html><head>
              <title>Fallback HTML Title</title>
              <meta name="description" content="Fallback HTML desc" />
              <meta property="og:site_name" content="Facebook" />
              <meta property="og:title" content="Feathered Launch &amp; Community Update" />
              <meta property="og:description" content="See what&apos;s new on Feathered today." />
              <meta property="og:image" content="https://scontent.xx.fbcdn.net/v/preview.jpg" />
              <meta name="twitter:title" content="Twitter Title" />
              <meta name="twitter:image" content="https://scontent.xx.fbcdn.net/v/twitter.jpg" />
            </head></html>
        """.trimIndent()

        val preview = LinkPreviewService.parseMetadataFromHtml(
            html = html,
            originalUrl = "https://www.facebook.com/feathered/posts/101"
        )
        assertNotNull(preview)
        assertEquals("Feathered Launch & Community Update", preview!!.title)
        assertEquals("See what's new on Feathered today.", preview.description)
        assertEquals("https://scontent.xx.fbcdn.net/v/preview.jpg", preview.image)
        assertEquals("Facebook", preview.siteName)
        assertEquals("facebook.com", preview.domain)
        assertFalse(preview.isFaviconOnly)
    }

    @Test
    fun parseMetadataFromHtml_twitterCardFallbackForNewsArticle() {
        val html = """
            <html><head>
              <title>Breaking News | Daily News</title>
              <meta name="twitter:title" content="Global Tech Summit Opens" />
              <meta name="twitter:description" content="Leaders gather to discuss open web standards." />
              <meta name="twitter:image" content="/images/summit-hero.jpg" />
            </head></html>
        """.trimIndent()

        val preview = LinkPreviewService.parseMetadataFromHtml(
            html = html,
            originalUrl = "https://news.example.com/articles/tech-summit"
        )
        assertNotNull(preview)
        assertEquals("Global Tech Summit Opens", preview!!.title)
        assertEquals("Leaders gather to discuss open web standards.", preview.description)
        assertEquals("https://news.example.com/images/summit-hero.jpg", preview.image)
        assertEquals("news.example.com", preview.domain)
        assertFalse(preview.isFaviconOnly)
    }

    @Test
    fun parseMetadataFromHtml_schemaOrgJsonLdImageForBlogPost() {
        val html = """
            <html><head>
              <title>Engineering Blog Post</title>
              <meta name="description" content="Deep dive into caching." />
              <script type="application/ld+json">
                {
                  "@context": "https://schema.org",
                  "@type": "BlogPosting",
                  "headline": "Deep Dive Into Caching",
                  "image": { "@type": "ImageObject", "url": "https://cdn.myblog.dev/covers/caching.webp" }
                }
              </script>
            </head></html>
        """.trimIndent()

        val preview = LinkPreviewService.parseMetadataFromHtml(
            html = html,
            originalUrl = "https://myblog.dev/caching"
        )
        assertNotNull(preview)
        assertEquals("Engineering Blog Post", preview!!.title)
        assertEquals("Deep dive into caching.", preview.description)
        assertEquals("https://cdn.myblog.dev/covers/caching.webp", preview.image)
        assertFalse(preview.isFaviconOnly)
    }

    @Test
    fun parseMetadataFromHtml_ordinaryWebsiteFallsBackToFaviconWithoutInventingImage() {
        val html = """
            <html><head>
              <title>Simple Docs Site</title>
              <meta name="description" content="Plain HTML documentation page." />
              <link rel="icon" href="/assets/icon.png" />
            </head></html>
        """.trimIndent()

        val preview = LinkPreviewService.parseMetadataFromHtml(
            html = html,
            originalUrl = "https://docs.ordinarysite.org/guide"
        )
        assertNotNull(preview)
        assertEquals("Simple Docs Site", preview!!.title)
        assertEquals("Plain HTML documentation page.", preview.description)
        assertEquals("https://docs.ordinarysite.org/assets/icon.png", preview.image)
        assertTrue(preview.isFaviconOnly)
    }
}

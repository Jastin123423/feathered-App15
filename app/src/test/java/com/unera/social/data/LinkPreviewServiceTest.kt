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

    @Test
    fun parseMetadataFromHtml_prioritizesFeatureImageOverWebIconInMultipleMetaTags() {
        val html = """
            <html><head>
              <title>Modern Magazine</title>
              <link rel="icon" href="https://mag.example.com/favicon.ico" />
              <meta property="og:image" content="https://mag.example.com/wp-content/uploads/cropped-site-icon-192x192.png" />
              <meta property="og:image" content="https://mag.example.com/wp-content/uploads/2026/12/feature-story-cover.jpg" />
            </head></html>
        """.trimIndent()

        val preview = LinkPreviewService.parseMetadataFromHtml(
            html = html,
            originalUrl = "https://mag.example.com/2026/12/feature-story"
        )
        assertNotNull(preview)
        assertEquals(
            "https://mag.example.com/wp-content/uploads/2026/12/feature-story-cover.jpg",
            preview!!.image
        )
        assertFalse(preview.isFaviconOnly)
    }

    @Test
    fun parseMetadataFromHtml_prioritizesArticlePrimaryImageOverOrganizationLogoInJsonLdGraph() {
        val html = """
            <html><head>
              <title>Breaking Story</title>
              <link rel="apple-touch-icon" href="/apple-touch-icon.png" />
              <script type="application/ld+json">
                {
                  "@context": "https://schema.org",
                  "@graph": [
                    {
                      "@type": "Organization",
                      "@id": "https://news.site/#organization",
                      "name": "News Site",
                      "image": "https://news.site/assets/site-icon-180x180.png"
                    },
                    {
                      "@type": "ImageObject",
                      "@id": "https://news.site/story/#primaryimage",
                      "url": "https://news.site/uploads/hero-breaking-photo.webp"
                    },
                    {
                      "@type": "WebPage",
                      "primaryImageOfPage": { "@id": "https://news.site/story/#primaryimage" }
                    }
                  ]
                }
              </script>
            </head></html>
        """.trimIndent()

        val preview = LinkPreviewService.parseMetadataFromHtml(
            html = html,
            originalUrl = "https://news.site/story"
        )
        assertNotNull(preview)
        assertEquals("https://news.site/uploads/hero-breaking-photo.webp", preview!!.image)
        assertFalse(preview.isFaviconOnly)
    }

    @Test
    fun parseMetadataFromHtml_extractsFeaturedBodyImageBeforeFallingBackToWebIcon() {
        val html = """
            <html>
              <head>
                <title>Travel Blog Without OG Image</title>
                <link rel="icon" href="/favicon.ico" />
              </head>
              <body>
                <header><img class="site-logo" src="/images/logo.png" width="120" height="40" /></header>
                <article>
                  <img class="author-avatar" src="/images/author.jpg" width="48" height="48" />
                  <img class="wp-post-image featured-image" data-src="/uploads/mountain-sunrise-hero.jpg" width="1200" height="630" />
                </article>
              </body>
            </html>
        """.trimIndent()

        val preview = LinkPreviewService.parseMetadataFromHtml(
            html = html,
            originalUrl = "https://travel.example.com/sunrise"
        )
        assertNotNull(preview)
        assertEquals("https://travel.example.com/uploads/mountain-sunrise-hero.jpg", preview!!.image)
        assertFalse(preview.isFaviconOnly)
    }

    @Test
    fun prepareDirectAnalyticsUrl_stripsSocialAndReferralUtmParamsWhileKeepingRealParams() {
        val dirty = "https://example.com/watch?v=abc123&utm_source=feathered&utm_medium=social&utm_campaign=share&fbclid=IwAR999#comments"
        assertEquals(
            "https://example.com/watch?v=abc123#comments",
            LinkPreviewService.prepareDirectAnalyticsUrl(dirty)
        )

        val clean = "https://example.com/article?id=42&page=2"
        assertEquals(clean, LinkPreviewService.prepareDirectAnalyticsUrl(clean))
    }

    @Test
    fun buildDirectMobileUserAgent_removesWebViewTokenForStandardChromeUa() {
        val webViewUa = "Mozilla/5.0 (Linux; Android 14; Pixel 8 Build/AP1A; wv) AppleWebKit/537.36 (KHTML, like Gecko) Version/4.0 Chrome/124.0.6367.82 Mobile Safari/537.36"
        val normalized = com.unera.social.ui.components.buildDirectMobileUserAgent(webViewUa)
        assertFalse(normalized.contains("; wv"))
        assertFalse(normalized.contains("Version/4.0"))
        assertTrue(normalized.contains("Chrome/124.0.6367.82"))
    }
}

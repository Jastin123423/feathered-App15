/**
 * Cloudflare Pages Function: GET /api/link-preview?url=ENCODED_URL
 *
 * Secure Facebook-style link preview metadata extractor for FEATHERED.
 *
 * Security protections:
 * - Restricts schemes strictly to http: and https: (rejects file:, data:, javascript:, etc.)
 * - Rejects embedded credentials, non-standard ports, localhost, internal TLDs, and
 *   private/loopback/link-local/CGNAT/metadata IPv4 & IPv6 addresses.
 * - Prevents redirect-based SSRF via manual redirect handling (max 4 hops, re-validating every hop).
 * - Enforces 6s fetch timeout and 512 KB streaming HTML body cap.
 * - Caches successful previews at the Cloudflare Edge (6h TTL).
 * - Never exposes credentials or internal errors.
 */

export interface LinkPreviewResponse {
  url: string;
  title: string;
  description: string;
  image: string | null;
  domain: string;
  site_name: string;
  is_favicon_only: boolean;
}

const MAX_REDIRECT_HOPS = 4;
const FETCH_TIMEOUT_MS = 6_000;
const MAX_HTML_BYTES = 512 * 1024; // 512 KB
const EDGE_CACHE_TTL_SECONDS = 6 * 60 * 60; // 6 hours
const BROWSER_UA =
  "Mozilla/5.0 (compatible; FeatheredLinkPreview/1.0; +https://featheredsocial.site) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36";

const YOUTUBE_ID_RE =
  /(?:youtube\.com\/(?:watch\?(?:.*&)?v=|shorts\/|embed\/|live\/)|youtu\.be\/)([a-zA-Z0-9_-]{11})/i;

function jsonResponse(body: unknown, status = 200, cacheSeconds = 0): Response {
  const headers: Record<string, string> = {
    "Content-Type": "application/json; charset=utf-8",
    "X-Content-Type-Options": "nosniff",
  };
  if (cacheSeconds > 0) {
    headers["Cache-Control"] = `public, max-age=${cacheSeconds}, s-maxage=${cacheSeconds}`;
  } else {
    headers["Cache-Control"] = "no-store";
  }
  return new Response(JSON.stringify(body), { status, headers });
}

function isBlockedIpv4(ip: string): boolean {
  const parts = ip.split(".").map((n) => Number(n));
  if (parts.length !== 4 || parts.some((n) => !Number.isInteger(n) || n < 0 || n > 255)) {
    return true;
  }
  const [a, b] = parts;
  if (a === 0 || a === 10 || a === 127) return true; // 0/8, 10/8, 127/8
  if (a === 100 && b >= 64 && b <= 127) return true; // CGNAT 100.64/10
  if (a === 169 && b === 254) return true; // Link-local & cloud metadata 169.254.169.254
  if (a === 172 && b >= 16 && b <= 31) return true; // 172.16/12
  if (a === 192 && b === 168) return true; // 192.168/16
  if (a === 198 && (b === 18 || b === 19)) return true; // Benchmarking 198.18/15
  if (a >= 224) return true; // Multicast & reserved
  return false;
}

function isBlockedIpv6(rawHost: string): boolean {
  const ip = rawHost.replace(/^\[|\]$/g, "").toLowerCase();
  if (ip === "::1" || ip === "::" || ip === "0:0:0:0:0:0:0:1") return true;
  if (ip.startsWith("fc") || ip.startsWith("fd")) return true; // fc00::/7 ULA
  if (ip.startsWith("fe8") || ip.startsWith("fe9") || ip.startsWith("fea") || ip.startsWith("feb")) {
    return true; // fe80::/10 link-local
  }
  if (ip.startsWith("ff")) return true; // Multicast
  // IPv4-mapped IPv6 (::ffff:a.b.c.d)
  const v4Mapped = ip.match(/::ffff:(\d{1,3}(?:\.\d{1,3}){3})$/);
  if (v4Mapped) return isBlockedIpv4(v4Mapped[1]);
  return false;
}

function parseAndValidatePublicUrl(rawUrl: string): URL | null {
  let parsed: URL;
  try {
    parsed = new URL(rawUrl.trim());
  } catch {
    return null;
  }

  if (parsed.protocol !== "http:" && parsed.protocol !== "https:") return null;
  if (parsed.username || parsed.password) return null;
  if (parsed.port && parsed.port !== "80" && parsed.port !== "443") return null;

  const host = parsed.hostname.toLowerCase().replace(/\.$/, "");
  if (!host) return null;

  // Reject localhost, internal TLDs, single-label hosts, metadata endpoints
  if (
    host === "localhost" ||
    host.endsWith(".localhost") ||
    host.endsWith(".local") ||
    host.endsWith(".internal") ||
    host.endsWith(".home.arpa") ||
    host.endsWith(".localdomain") ||
    host === "metadata" ||
    host === "metadata.google.internal"
  ) {
    return null;
  }

  // IPv6 literal check
  if (host.includes(":")) {
    if (isBlockedIpv6(host)) return null;
    return parsed;
  }

  // Obfuscated numeric/hex IP check
  if (/^(0x[0-9a-f]+|\d+)$/i.test(host)) return null;

  // IPv4 literal check
  if (/^\d{1,3}(\.\d{1,3}){3}$/.test(host)) {
    if (isBlockedIpv4(host)) return null;
    return parsed;
  }

  // Require public multi-label hostname
  if (!host.includes(".")) return null;
  return parsed;
}

function extractDisplayDomain(url: URL): string {
  return url.hostname.toLowerCase().replace(/^(www\.|m\.)/, "");
}

function decodeHtmlEntities(input: string): string {
  if (!input.includes("&")) return input;
  return input
    .replace(/&amp;/g, "&")
    .replace(/&quot;/g, '"')
    .replace(/&#34;/g, '"')
    .replace(/&#39;/g, "'")
    .replace(/&#x27;/gi, "'")
    .replace(/&apos;/g, "'")
    .replace(/&lt;/g, "<")
    .replace(/&gt;/g, ">")
    .replace(/&nbsp;/g, " ")
    .replace(/&mdash;/g, "—")
    .replace(/&ndash;/g, "–")
    .replace(/&hellip;/g, "…")
    .replace(/&#(\d{1,7});/g, (m, code) => {
      const n = Number(code);
      return n >= 32 && n <= 0x10ffff ? String.fromCodePoint(n) : m;
    })
    .replace(/&#x([0-9a-f]{1,6});/gi, (m, hex) => {
      const n = parseInt(hex, 16);
      return n >= 32 && n <= 0x10ffff ? String.fromCodePoint(n) : m;
    });
}

function resolveSafeAssetUrl(baseUrl: string, rawAsset?: string | null): string | null {
  if (!rawAsset || !rawAsset.trim()) return null;
  try {
    const cleaned = decodeHtmlEntities(rawAsset.trim());
    const resolved = new URL(cleaned, baseUrl).toString();
    return parseAndValidatePublicUrl(resolved) ? resolved : null;
  } catch {
    return null;
  }
}

function extractMetaMap(html: string): Record<string, string> {
  const map: Record<string, string> = {};
  const metaTagRe = /<meta\b[^>]*>/gi;
  const attrRe = /([a-zA-Z0-9_:-]+)\s*=\s*(?:"([^"]*)"|'([^']*)'|([^\s"'=<>`]+))/g;

  for (const tagMatch of html.matchAll(metaTagRe)) {
    const tag = tagMatch[0];
    let key = "";
    let content = "";
    for (const attr of tag.matchAll(attrRe)) {
      const name = attr[1].toLowerCase();
      const val = (attr[2] ?? attr[3] ?? attr[4] ?? "").trim();
      if ((name === "property" || name === "name" || name === "itemprop") && !key && val) {
        key = val.toLowerCase();
      } else if (name === "content" && val) {
        content = val;
      }
    }
    if (key && content && !(key in map)) {
      map[key] = content;
    }
  }
  return map;
}

function extractSchemaImageField(val: unknown): string | null {
  if (typeof val === "string" && val.trim()) return val.trim();
  if (Array.isArray(val)) {
    for (const item of val) {
      const found = extractSchemaImageField(item);
      if (found) return found;
    }
    return null;
  }
  if (val && typeof val === "object") {
    const obj = val as Record<string, unknown>;
    if (typeof obj.url === "string" && obj.url.trim()) return obj.url.trim();
    if (typeof obj.contentUrl === "string" && obj.contentUrl.trim()) return obj.contentUrl.trim();
  }
  return null;
}

function extractSchemaOrg(html: string): { image: string | null; title: string | null; description: string | null } {
  const re = /<script\b[^>]*type\s*=\s*["']application\/ld\+json["'][^>]*>([\s\S]*?)<\/script>/gi;
  let image: string | null = null;
  let title: string | null = null;
  let description: string | null = null;

  const inspect = (node: unknown) => {
    if (!node || typeof node !== "object") return;
    if (Array.isArray(node)) {
      for (const item of node.slice(0, 10)) inspect(item);
      return;
    }
    const obj = node as Record<string, unknown>;
    if (!image) {
      image = extractSchemaImageField(obj.image) ?? extractSchemaImageField(obj.thumbnailUrl);
    }
    if (!title) {
      if (typeof obj.headline === "string" && obj.headline.trim()) title = obj.headline.trim();
      else if (typeof obj.name === "string" && obj.name.trim()) title = obj.name.trim();
    }
    if (!description && typeof obj.description === "string" && obj.description.trim()) {
      description = obj.description.trim();
    }
    if (obj["@graph"]) inspect(obj["@graph"]);
  };

  for (const match of html.matchAll(re)) {
    try {
      inspect(JSON.parse(match[1].trim()));
    } catch {
      // Ignore malformed JSON-LD blocks
    }
    if (image && title && description) break;
  }

  return { image, title, description };
}

function extractFavicon(html: string, finalUrl: string): string | null {
  const linkRe = /<link\b[^>]*>/gi;
  const attrRe = /([a-zA-Z0-9_:-]+)\s*=\s*(?:"([^"]*)"|'([^']*)'|([^\s"'=<>`]+))/g;
  let appleTouch: string | null = null;
  let standardIcon: string | null = null;

  for (const match of html.matchAll(linkRe)) {
    let rel = "";
    let href = "";
    for (const attr of match[0].matchAll(attrRe)) {
      const name = attr[1].toLowerCase();
      const val = (attr[2] ?? attr[3] ?? attr[4] ?? "").trim();
      if (name === "rel") rel = val.toLowerCase();
      if (name === "href") href = val;
    }
    if (!href) continue;
    if (rel.includes("apple-touch-icon") && !appleTouch) {
      appleTouch = resolveSafeAssetUrl(finalUrl, href);
    } else if (rel.includes("icon") && !standardIcon) {
      standardIcon = resolveSafeAssetUrl(finalUrl, href);
    }
  }
  return appleTouch ?? standardIcon ?? resolveSafeAssetUrl(finalUrl, "/favicon.ico");
}

async function fetchYoutubeOEmbed(targetUrl: string, videoId: string): Promise<LinkPreviewResponse | null> {
  const controller = new AbortController();
  const timer = setTimeout(() => controller.abort(), FETCH_TIMEOUT_MS);
  try {
    const resp = await fetch(
      `https://www.youtube.com/oembed?url=${encodeURIComponent(targetUrl)}&format=json`,
      {
        signal: controller.signal,
        headers: { Accept: "application/json", "User-Agent": BROWSER_UA },
      }
    );
    if (!resp.ok) return null;
    const data = (await resp.json()) as { title?: string; author_name?: string; thumbnail_url?: string };
    const title = (data.title ?? "").trim();
    if (!title) return null;
    const thumb =
      resolveSafeAssetUrl(targetUrl, data.thumbnail_url) ??
      `https://i.ytimg.com/vi/${videoId}/hqdefault.jpg`;
    return {
      url: targetUrl,
      title: title.slice(0, 240),
      description: data.author_name ? `Watch on YouTube • ${data.author_name.trim()}` : "Watch on YouTube",
      image: thumb,
      domain: "youtube.com",
      site_name: "YouTube",
      is_favicon_only: false,
    };
  } catch {
    return null;
  } finally {
    clearTimeout(timer);
  }
}

async function fetchHtmlSafely(startUrl: URL): Promise<{ finalUrl: URL; html: string } | null> {
  let current = startUrl;

  for (let hop = 0; hop <= MAX_REDIRECT_HOPS; hop++) {
    const controller = new AbortController();
    const timer = setTimeout(() => controller.abort(), FETCH_TIMEOUT_MS);
    try {
      const resp = await fetch(current.toString(), {
        method: "GET",
        redirect: "manual",
        signal: controller.signal,
        headers: {
          Accept: "text/html,application/xhtml+xml;q=0.9,*/*;q=0.8",
          "Accept-Language": "en-US,en;q=0.9",
          "User-Agent": BROWSER_UA,
        },
      });

      if (resp.status >= 300 && resp.status < 400) {
        const location = resp.headers.get("Location");
        if (!location) return null;
        let nextUrl: URL | null = null;
        try {
          nextUrl = parseAndValidatePublicUrl(new URL(location, current.toString()).toString());
        } catch {
          return null;
        }
        if (!nextUrl) return null;
        current = nextUrl;
        continue;
      }

      if (!resp.ok) return null;

      const contentType = (resp.headers.get("Content-Type") ?? "").toLowerCase();
      if (contentType && !contentType.includes("text/html") && !contentType.includes("application/xhtml")) {
        return null;
      }

      const reader = resp.body?.getReader();
      if (!reader) return null;

      const chunks: Uint8Array[] = [];
      let received = 0;
      const decoder = new TextDecoder("utf-8", { fatal: false });
      let html = "";

      while (received < MAX_HTML_BYTES) {
        const { done, value } = await reader.read();
        if (done || !value) break;
        const slice = received + value.byteLength > MAX_HTML_BYTES
          ? value.subarray(0, MAX_HTML_BYTES - received)
          : value;
        chunks.push(slice);
        received += slice.byteLength;
        html += decoder.decode(slice, { stream: true });
        if (received >= 32 * 1024 && /<\/head>/i.test(html) && !/application\/ld\+json/i.test(html)) {
          await reader.cancel();
          break;
        }
      }
      html += decoder.decode();
      return { finalUrl: current, html };
    } catch {
      return null;
    } finally {
      clearTimeout(timer);
    }
  }
  return null;
}

export const onRequestGet: PagesFunction = async (context) => {
  const reqUrl = new URL(context.request.url);
  const rawTarget = reqUrl.searchParams.get("url");
  if (!rawTarget) {
    return jsonResponse({ error: "Missing required 'url' query parameter." }, 400);
  }

  const validatedUrl = parseAndValidatePublicUrl(rawTarget);
  if (!validatedUrl) {
    return jsonResponse({ error: "Invalid or disallowed URL." }, 400);
  }

  // Check Cloudflare Edge cache first
  const cache = caches.default;
  const cacheKey = new Request(
    `https://featheredsocial.site/__cache/link-preview?url=${encodeURIComponent(validatedUrl.toString())}`,
    { method: "GET" }
  );
  const cachedResp = await cache.match(cacheKey);
  if (cachedResp) {
    return cachedResp;
  }

  // 1. YouTube reliable fast-path (avoids bot blocks)
  const ytMatch = validatedUrl.toString().match(YOUTUBE_ID_RE);
  if (ytMatch?.[1]) {
    const ytPreview = await fetchYoutubeOEmbed(validatedUrl.toString(), ytMatch[1]);
    if (ytPreview) {
      const resp = jsonResponse({ success: true, preview: ytPreview, ...ytPreview }, 200, EDGE_CACHE_TTL_SECONDS);
      context.waitUntil(cache.put(cacheKey, resp.clone()));
      return resp;
    }
  }

  // 2. Fetch webpage HTML safely
  const fetched = await fetchHtmlSafely(validatedUrl);
  const domain = extractDisplayDomain(fetched?.finalUrl ?? validatedUrl);

  if (!fetched) {
    // Graceful fallback if site blocks bots or times out
    const fallbackFavicon = resolveSafeAssetUrl(validatedUrl.toString(), "/favicon.ico");
    const fallback: LinkPreviewResponse = {
      url: validatedUrl.toString(),
      title: domain,
      description: "",
      image: fallbackFavicon,
      domain,
      site_name: domain,
      is_favicon_only: Boolean(fallbackFavicon),
    };
    return jsonResponse({ success: true, preview: fallback, ...fallback }, 200, 300);
  }

  const meta = extractMetaMap(fetched.html);
  const schema = extractSchemaOrg(fetched.html);
  const finalUrlStr = fetched.finalUrl.toString();

  // Strict Image Priority: og:image -> twitter:image -> Schema.org -> favicon
  const rawPrimaryImage =
    meta["og:image:secure_url"] ||
    meta["og:image"] ||
    meta["og:image:url"] ||
    meta["twitter:image"] ||
    meta["twitter:image:src"] ||
    schema.image ||
    null;

  const resolvedPrimaryImage = resolveSafeAssetUrl(finalUrlStr, rawPrimaryImage);
  const faviconUrl = extractFavicon(fetched.html, finalUrlStr);
  const finalImage = resolvedPrimaryImage ?? faviconUrl;
  const isFaviconOnly = !resolvedPrimaryImage && Boolean(faviconUrl);

  // Strict Title Priority: og:title -> twitter:title -> HTML <title>
  const htmlTitleMatch = fetched.html.match(/<title\b[^>]*>([\s\S]*?)<\/title>/i);
  const htmlTitle = htmlTitleMatch?.[1]?.replace(/\s+/g, " ").trim() || "";
  const title = decodeHtmlEntities(
    meta["og:title"] || meta["twitter:title"] || htmlTitle || schema.title || domain
  )
    .trim()
    .slice(0, 240);

  // Strict Description Priority: og:description -> twitter:description -> HTML meta description
  const description = decodeHtmlEntities(
    meta["og:description"] || meta["twitter:description"] || meta["description"] || schema.description || ""
  )
    .trim()
    .slice(0, 400);

  // Strict Website Name Priority: og:site_name -> website domain
  const siteName = decodeHtmlEntities(meta["og:site_name"] || domain)
    .trim()
    .slice(0, 80);

  const preview: LinkPreviewResponse = {
    url: validatedUrl.toString(),
    title: title || domain,
    description,
    image: finalImage,
    domain,
    site_name: siteName || domain,
    is_favicon_only: isFaviconOnly,
  };

  const resp = jsonResponse({ success: true, preview, ...preview }, 200, EDGE_CACHE_TTL_SECONDS);
  context.waitUntil(cache.put(cacheKey, resp.clone()));
  return resp;
};

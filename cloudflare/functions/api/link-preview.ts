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

function isLikelyWebIconUrl(rawUrl?: string | null): boolean {
  if (!rawUrl || !rawUrl.trim()) return false;
  const lower = rawUrl.trim().toLowerCase();
  const pathOnly = lower.split("?")[0].split("#")[0];
  if (pathOnly.endsWith(".ico")) return true;
  if (
    lower.includes("favicon") ||
    lower.includes("apple-touch-icon") ||
    lower.includes("android-chrome") ||
    lower.includes("mstile-") ||
    lower.includes("safari-pinned-tab") ||
    lower.includes("site-icon") ||
    lower.includes("site_icon") ||
    lower.includes("web-app-manifest-") ||
    lower.includes("/icons/favicon") ||
    lower.includes("/favicons/")
  ) {
    return true;
  }
  if (/cropped-[^/]*-(?:32x32|48x48|64x64|96x96|128x128|150x150|180x180|192x192|270x270)\./.test(pathOnly)) {
    return true;
  }
  if (/(?:^|[/_\-.])(?:16x16|24x24|32x32|48x48|64x64)(?:[/_\-.]|$)/.test(pathOnly)) {
    return true;
  }
  if (/[?&](?:w|width|s|size)=(?:16|24|32|48|64)(?:&|$)/.test(lower)) {
    return true;
  }
  if (pathOnly.endsWith(".svg") && (pathOnly.includes("icon") || pathOnly.includes("logo"))) {
    return true;
  }
  return false;
}

function extractMetaLists(html: string): Record<string, string[]> {
  const map: Record<string, string[]> = {};
  const metaTagRe = /<meta\b[^>]*>/gi;
  const attrRe = /([a-zA-Z0-9_:-]+)\s*=\s*(?:"([^"]*)"|'([^']*)'|([^\s"'=<>`]+))/g;

  for (const tagMatch of html.matchAll(metaTagRe)) {
    const tag = tagMatch[0];
    const keys: string[] = [];
    let content = "";
    for (const attr of tag.matchAll(attrRe)) {
      const name = attr[1].toLowerCase();
      const val = (attr[2] ?? attr[3] ?? attr[4] ?? "").trim();
      if ((name === "property" || name === "name" || name === "itemprop") && val) {
        keys.push(val.toLowerCase());
      } else if (name === "content" && val) {
        content = val;
      }
    }
    if (keys.length > 0 && content) {
      for (const k of keys) {
        if (!map[k]) map[k] = [];
        if (!map[k].includes(content)) map[k].push(content);
      }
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

function extractSchemaOrg(html: string): {
  primaryImage: string | null;
  secondaryImage: string | null;
  title: string | null;
  description: string | null;
} {
  const re = /<script\b[^>]*type\s*=\s*["']application\/ld\+json["'][^>]*>([\s\S]*?)<\/script>/gi;
  let primaryImage: string | null = null;
  let secondaryImage: string | null = null;
  let title: string | null = null;
  let description: string | null = null;

  const primaryTypes = new Set([
    "article", "newsarticle", "blogposting", "reportagearticle", "techarticle",
    "webpage", "itempage", "product", "videoobject", "recipe", "event",
    "course", "creativework", "socialmediaposting", "liveblogposting",
  ]);
  const nonContentTypes = new Set(["organization", "person", "website", "breadcrumblist"]);

  const collectById = (node: unknown, out: Map<string, string>) => {
    if (!node || typeof node !== "object") return;
    if (Array.isArray(node)) {
      for (const item of node.slice(0, 25)) collectById(item, out);
      return;
    }
    const obj = node as Record<string, unknown>;
    const id = typeof obj["@id"] === "string" ? obj["@id"].trim() : "";
    const url =
      (typeof obj.url === "string" && obj.url.trim()) ||
      (typeof obj.contentUrl === "string" && obj.contentUrl.trim()) ||
      "";
    if (id && url) out.set(id, url);
    if (obj["@graph"]) collectById(obj["@graph"], out);
  };

  const resolveRefOrImage = (val: unknown, byId: Map<string, string>): string | null => {
    if (val && typeof val === "object" && !Array.isArray(val)) {
      const obj = val as Record<string, unknown>;
      if (typeof obj["@id"] === "string" && !obj.url && !obj.contentUrl) {
        const hit = byId.get(obj["@id"].trim());
        if (hit) return hit;
      }
    }
    return extractSchemaImageField(val);
  };

  const inspect = (node: unknown, byId: Map<string, string>) => {
    if (!node || typeof node !== "object") return;
    if (Array.isArray(node)) {
      for (const item of node.slice(0, 25)) inspect(item, byId);
      return;
    }
    const obj = node as Record<string, unknown>;
    const rawType = obj["@type"];
    const types = Array.isArray(rawType)
      ? rawType.map((t) => String(t).toLowerCase())
      : typeof rawType === "string"
        ? [rawType.toLowerCase()]
        : [];
    const isPrimaryContent = types.some((t) => primaryTypes.has(t));
    const isOrgOrSite = types.length > 0 && types.every((t) => nonContentTypes.has(t));

    const primaryFieldImg = resolveRefOrImage(obj.primaryImageOfPage, byId);
    const nodeImg = resolveRefOrImage(obj.image, byId) ?? resolveRefOrImage(obj.thumbnailUrl, byId);

    if (!primaryImage) {
      if (primaryFieldImg && !isLikelyWebIconUrl(primaryFieldImg)) primaryImage = primaryFieldImg;
      else if (isPrimaryContent && nodeImg && !isLikelyWebIconUrl(nodeImg)) primaryImage = nodeImg;
    }
    if (!secondaryImage && !isOrgOrSite && nodeImg && !isLikelyWebIconUrl(nodeImg)) {
      const idStr = typeof obj["@id"] === "string" ? obj["@id"].toLowerCase() : "";
      if (!idStr.includes("logo") && !idStr.includes("favicon")) {
        secondaryImage = nodeImg;
      }
    }
    if (!title && !isOrgOrSite) {
      if (typeof obj.headline === "string" && obj.headline.trim()) title = obj.headline.trim();
      else if (typeof obj.name === "string" && obj.name.trim()) title = obj.name.trim();
    }
    if (!description && !isOrgOrSite && typeof obj.description === "string" && obj.description.trim()) {
      description = obj.description.trim();
    }
    if (obj["@graph"]) inspect(obj["@graph"], byId);
  };

  for (const match of html.matchAll(re)) {
    try {
      const parsed = JSON.parse(match[1].trim());
      const byId = new Map<string, string>();
      collectById(parsed, byId);
      inspect(parsed, byId);
    } catch {
      // Ignore malformed JSON-LD blocks
    }
    if (primaryImage && title && description) break;
  }

  return { primaryImage, secondaryImage, title, description };
}

function extractLinkImageHints(html: string, finalUrl: string): string[] {
  const results: string[] = [];
  const linkRe = /<link\b[^>]*>/gi;
  const attrRe = /([a-zA-Z0-9_:-]+)\s*=\s*(?:"([^"]*)"|'([^']*)'|([^\s"'=<>`]+))/g;
  for (const match of html.matchAll(linkRe)) {
    let rel = "";
    let asAttr = "";
    let href = "";
    for (const attr of match[0].matchAll(attrRe)) {
      const name = attr[1].toLowerCase();
      const val = (attr[2] ?? attr[3] ?? attr[4] ?? "").trim();
      if (name === "rel") rel = val.toLowerCase();
      if (name === "as") asAttr = val.toLowerCase();
      if (name === "href") href = val;
    }
    if (!href) continue;
    const isImageSrc = rel.split(/\s+/).includes("image_src");
    const isPreloadHero = rel.includes("preload") && asAttr === "image";
    if (isImageSrc || isPreloadHero) {
      const resolved = resolveSafeAssetUrl(finalUrl, href);
      if (resolved && !isLikelyWebIconUrl(resolved) && !results.includes(resolved)) {
        results.push(resolved);
      }
    }
  }
  return results;
}

function pickLargestFromSrcset(srcset?: string): string | null {
  if (!srcset) return null;
  let bestUrl: string | null = null;
  let bestWeight = -1;
  for (const entry of srcset.split(",")) {
    const parts = entry.trim().split(/\s+/).filter(Boolean);
    if (!parts.length) continue;
    const url = parts[0];
    const desc = (parts[1] ?? "").toLowerCase();
    let weight = 1;
    if (desc.endsWith("w")) weight = parseInt(desc.slice(0, -1), 10) || 0;
    else if (desc.endsWith("x")) weight = Math.round((parseFloat(desc.slice(0, -1)) || 1) * 400);
    if (weight > bestWeight) {
      bestWeight = weight;
      bestUrl = url;
    }
  }
  return bestUrl;
}

function extractFeaturedBodyImage(html: string, finalUrl: string): string | null {
  const sections: Array<[string, number]> = [];
  const articleMatch = html.match(/<article\b[^>]*>([\s\S]*?)<\/article>/i);
  if (articleMatch?.[1]) sections.push([articleMatch[1], 40]);
  const mainMatch = html.match(/<main\b[^>]*>([\s\S]*?)<\/main>/i);
  if (mainMatch?.[1]) sections.push([mainMatch[1], 25]);
  const figureMatch = html.match(/<figure\b[^>]*>([\s\S]*?)<\/figure>/i);
  if (figureMatch?.[1]) sections.push([figureMatch[1], 20]);
  sections.push([html, 0]);

  const imgRe = /<img\b[^>]*>/gi;
  const attrRe = /([a-zA-Z0-9_:-]+)\s*=\s*(?:"([^"]*)"|'([^']*)'|([^\s"'=<>`]+))/g;
  let bestUrl: string | null = null;
  let bestScore = -1e9;

  for (const [secHtml, boost] of sections) {
    let inspected = 0;
    for (const match of secHtml.matchAll(imgRe)) {
      if (++inspected > 60) break;
      const attrs: Record<string, string> = {};
      for (const attr of match[0].matchAll(attrRe)) {
        const val = (attr[2] ?? attr[3] ?? attr[4] ?? "").trim();
        if (val) attrs[attr[1].toLowerCase()] = val;
      }
      const candidateSrc =
        attrs["data-full-src"] ||
        attrs["data-large-file"] ||
        attrs["data-orig-file"] ||
        attrs["data-lazy-src"] ||
        attrs["data-src"] ||
        attrs["data-original"] ||
        pickLargestFromSrcset(attrs["srcset"] || attrs["data-srcset"]) ||
        attrs["src"];
      if (!candidateSrc) continue;
      if (/^(data:|blob:)/i.test(candidateSrc)) continue;

      const resolved = resolveSafeAssetUrl(finalUrl, candidateSrc);
      if (!resolved || isLikelyWebIconUrl(resolved)) continue;
      const pathOnly = resolved.toLowerCase().split("?")[0].split("#")[0];
      if (pathOnly.endsWith(".svg") || pathOnly.endsWith(".ico")) continue;

      const w = parseInt((attrs["width"] ?? "").replace(/\D+/g, ""), 10);
      const h = parseInt((attrs["height"] ?? "").replace(/\D+/g, ""), 10);
      if ((w > 0 && w < 200) || (h > 0 && h < 120)) continue;

      const metaText = `${attrs["class"] ?? ""} ${attrs["id"] ?? ""} ${attrs["alt"] ?? ""} ${pathOnly}`.toLowerCase();
      if (/\b(avatar|gravatar|logo|brand|favicon|emoji|smiley|badge|spinner|loader|pixel|spacer|tracking|advert|ad-banner|doubleclick)\b/.test(metaText)) {
        continue;
      }

      let score = boost;
      if (/(wp-post-image|featured|post-thumbnail|hero|article-image|cover|lead-image|entry-image|attachment-full|attachment-large)/.test(metaText)) {
        score += 60;
      }
      if ((attrs["fetchpriority"] ?? "").toLowerCase() === "high") score += 30;
      if (w >= 600) score += 35;
      else if (w >= 400) score += 20;
      if (h >= 300) score += 15;
      if (/\.(jpe?g|webp)$/.test(pathOnly)) score += 10;
      score -= Math.floor(inspected / 4);

      if (score > bestScore) {
        bestScore = score;
        bestUrl = resolved;
      }
    }
    if (bestUrl && bestScore >= 40) break;
  }
  return bestUrl;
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
        if (
          received >= 32 * 1024 &&
          /<\/head>/i.test(html) &&
          /(og:image|twitter:image)/i.test(html) &&
          !/application\/ld\+json/i.test(html)
        ) {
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

  const metaLists = extractMetaLists(fetched.html);
  const firstMeta = (key: string) => metaLists[key]?.[0] ?? "";
  const schema = extractSchemaOrg(fetched.html);
  const finalUrlStr = fetched.finalUrl.toString();

  // Strict Feature Image Priority over Web Icon:
  // og:image -> twitter:image -> Schema.org primary -> link hints -> featured body <img> -> favicon fallback
  const rawCandidates: string[] = [
    ...(metaLists["og:image:secure_url"] ?? []),
    ...(metaLists["og:image"] ?? []),
    ...(metaLists["og:image:url"] ?? []),
    ...(metaLists["twitter:image"] ?? []),
    ...(metaLists["twitter:image:src"] ?? []),
    ...(schema.primaryImage ? [schema.primaryImage] : []),
    ...extractLinkImageHints(fetched.html, finalUrlStr),
    ...(metaLists["image"] ?? []),
    ...(metaLists["thumbnail"] ?? []),
    ...(schema.secondaryImage ? [schema.secondaryImage] : []),
    ...(extractFeaturedBodyImage(fetched.html, finalUrlStr) ? [extractFeaturedBodyImage(fetched.html, finalUrlStr)!] : []),
  ];

  const resolvedCandidates = Array.from(
    new Set(rawCandidates.map((c) => resolveSafeAssetUrl(finalUrlStr, c)).filter((u): u is string => Boolean(u)))
  );
  const bestFeatureImage = resolvedCandidates.find((u) => !isLikelyWebIconUrl(u)) ?? null;
  const faviconUrl =
    extractFavicon(fetched.html, finalUrlStr) ??
    resolvedCandidates.find((u) => isLikelyWebIconUrl(u)) ??
    null;

  const finalImage = bestFeatureImage ?? faviconUrl;
  const isFaviconOnly = !bestFeatureImage && Boolean(finalImage);

  // Strict Title Priority: og:title -> twitter:title -> HTML <title>
  const htmlTitleMatch = fetched.html.match(/<title\b[^>]*>([\s\S]*?)<\/title>/i);
  const htmlTitle = htmlTitleMatch?.[1]?.replace(/\s+/g, " ").trim() || "";
  const title = decodeHtmlEntities(
    firstMeta("og:title") || firstMeta("twitter:title") || htmlTitle || schema.title || domain
  )
    .trim()
    .slice(0, 240);

  // Strict Description Priority: og:description -> twitter:description -> HTML meta description
  const description = decodeHtmlEntities(
    firstMeta("og:description") || firstMeta("twitter:description") || firstMeta("description") || schema.description || ""
  )
    .trim()
    .slice(0, 400);

  // Strict Website Name Priority: og:site_name -> website domain
  const siteName = decodeHtmlEntities(firstMeta("og:site_name") || domain)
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

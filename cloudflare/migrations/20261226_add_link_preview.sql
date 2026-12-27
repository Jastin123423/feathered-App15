-- FEATHERED Link Preview Migration (Cloudflare D1 / SQLite)
-- Backward-compatible: existing posts keep link_preview = NULL.

ALTER TABLE posts ADD COLUMN link_preview TEXT DEFAULT NULL;

-- Example parameterized write in POST /api/posts:
--   const serializedLinkPreview =
--     body.link_preview && typeof body.link_preview === "object" && body.link_preview.url
--       ? JSON.stringify({
--           url: String(body.link_preview.url).slice(0, 2048),
--           title: String(body.link_preview.title ?? "").slice(0, 240),
--           description: String(body.link_preview.description ?? "").slice(0, 400),
--           image: body.link_preview.image ? String(body.link_preview.image).slice(0, 2048) : null,
--           domain: String(body.link_preview.domain ?? "").slice(0, 120),
--           site_name: String(body.link_preview.site_name ?? "").slice(0, 80),
--           is_favicon_only: Boolean(body.link_preview.is_favicon_only),
--         })
--       : null;
--
--   INSERT INTO posts (..., link_preview) VALUES (..., ?);
--
-- Example parameterized update in PATCH /api/posts/:id:
--   UPDATE posts SET content = ?, ..., link_preview = ? WHERE id = ? AND user_id = ?;
--
-- Example read in GET /api/feeds & GET /api/posts:
--   SELECT ..., link_preview FROM posts ...
--   (Parse JSON string if present, or return as-is; Android & Web both accept JSON object or JSON string.)

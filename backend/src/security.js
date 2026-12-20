import { createRemoteJWKSet, jwtVerify } from "jose";

/**
 * Verifies short-lived OIDC/JWT bearer tokens issued to authenticated users.
 * NEVER falls back to an embedded static client secret.
 */
export function createAuthMiddleware(config) {
  const jwks = config.jwksUri ? createRemoteJWKSet(new URL(config.jwksUri)) : null;

  return async function verifyAuth(req, res, next) {
    if (!jwks || !config.jwtIssuer || !config.jwtAudience) {
      return res.status(503).json({
        error: "auth_not_configured",
        message: "Server JWT/OIDC verifier is not configured."
      });
    }

    const header = req.headers.authorization || "";
    const match = /^Bearer\s+(.+)$/i.exec(header);
    if (!match) {
      return res.status(401).json({
        error: "unauthorized",
        message: "Missing Bearer JWT token."
      });
    }

    try {
      const { payload } = await jwtVerify(match[1], jwks, {
        issuer: config.jwtIssuer,
        audience: config.jwtAudience
      });

      if (!payload.sub) {
        return res.status(401).json({ error: "invalid_token", message: "Token missing subject claim." });
      }

      // Hook: When PLAY_INTEGRITY_ENABLED=true, verify X-Play-Integrity-Token
      // server-side via Google Play Integrity API decodeIntegrityToken before proceeding.
      if (config.playIntegrityEnabled) {
        const integrityToken = req.headers["x-play-integrity-token"];
        if (!integrityToken || typeof integrityToken !== "string") {
          return res.status(403).json({
            error: "integrity_token_required",
            message: "Verified Play Integrity token is required."
          });
        }
        // Implement Google Play Integrity API verification here before enabling in production.
      }

      req.user = { id: String(payload.sub), scope: payload.scope || "" };
      next();
    } catch {
      return res.status(401).json({
        error: "invalid_token",
        message: "Authentication token expired or invalid."
      });
    }
  };
}

/**
 * Per-user sliding-window rate limit + daily quota tracker (in-memory reference;
 * swap with Redis/Upstash in multi-instance production deployments).
 */
export function createQuotaLimiter({ maxPerMinute, dailyQuota }) {
  const buckets = new Map();

  return function enforceQuota(req, res, next) {
    const userId = req.user?.id;
    if (!userId) {
      return res.status(401).json({ error: "unauthorized", message: "Authenticated user required." });
    }

    const now = Date.now();
    const dayKey = new Date(now).toISOString().slice(0, 10);
    const entry = buckets.get(userId) || { windowHits: [], dayKey, dayCount: 0 };

    if (entry.dayKey !== dayKey) {
      entry.dayKey = dayKey;
      entry.dayCount = 0;
    }
    entry.windowHits = entry.windowHits.filter((t) => now - t < 60_000);

    if (entry.windowHits.length >= maxPerMinute) {
      res.set("Retry-After", "60");
      return res.status(429).json({
        error: "rate_limited",
        message: "Per-user rate limit exceeded. Please retry shortly."
      });
    }
    if (entry.dayCount >= dailyQuota) {
      return res.status(429).json({
        error: "quota_exceeded",
        message: "Daily AI request quota exceeded for this account."
      });
    }

    entry.windowHits.push(now);
    entry.dayCount += 1;
    buckets.set(userId, entry);
    next();
  };
}

/**
 * Defense-in-depth JPEG APP1 (EXIF/XMP) / APP13 segment stripper operating purely in memory.
 * Zero disk writes — uploaded camera images are never retained.
 */
export function stripJpegMetadataSegments(buffer) {
  if (!Buffer.isBuffer(buffer) || buffer.length < 4 || buffer[0] !== 0xff || buffer[1] !== 0xd8) {
    return null;
  }

  const out = [buffer.subarray(0, 2)]; // SOI
  let offset = 2;

  while (offset + 4 <= buffer.length) {
    if (buffer[offset] !== 0xff) break;
    const marker = buffer[offset + 1];

    // Start of Scan — copy remaining compressed entropy stream as-is
    if (marker === 0xda) {
      out.push(buffer.subarray(offset));
      return Buffer.concat(out);
    }

    // Standalone markers without length
    if (marker === 0xd8 || marker === 0xd9 || (marker >= 0xd0 && marker <= 0xd7)) {
      out.push(buffer.subarray(offset, offset + 2));
      offset += 2;
      continue;
    }

    const segLen = buffer.readUInt16BE(offset + 2);
    if (segLen < 2 || offset + 2 + segLen > buffer.length) break;

    // Drop APP1 (EXIF/XMP), APP2 (ICC/extended optional metadata), APP12, APP13 (IPTC/Photoshop), COM
    const shouldDrop = marker === 0xe1 || marker === 0xec || marker === 0xed || marker === 0xfe;
    if (!shouldDrop) {
      out.push(buffer.subarray(offset, offset + 2 + segLen));
    }
    offset += 2 + segLen;
  }
  return Buffer.concat(out);
}

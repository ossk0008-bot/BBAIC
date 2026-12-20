import express from "express";
import { z } from "zod";
import { createAuthMiddleware, createQuotaLimiter, stripJpegMetadataSegments } from "./security.js";
import { fetchAvailableGroqModels, resolveModelWithFallback } from "./models.js";

const AnalyzeRequestSchema = z.object({
  imageBase64: z.string().min(16),
  prompt: z.string().min(1).max(1200).default("Analyze scene, lighting, composition, and camera settings."),
  modelId: z.string().min(1).max(120).optional(),
  userConsentGranted: z.literal(true)
});

export function createApp(overrides = {}) {
  const config = {
    groqApiKey: overrides.groqApiKey ?? process.env.GROQ_API_KEY ?? "",
    groqBaseUrl: overrides.groqBaseUrl ?? process.env.GROQ_BASE_URL ?? "https://api.groq.com/openai/v1",
    primaryModel: overrides.primaryModel ?? process.env.GROQ_PRIMARY_MODEL ?? "qwen/qwen3.8-27b",
    optionalTextModel: overrides.optionalTextModel ?? process.env.GROQ_OPTIONAL_TEXT_MODEL ?? "openai/gpt-oss-120b",
    fallbackModels:
      overrides.fallbackModels ??
      (process.env.GROQ_FALLBACK_MODELS || "openai/gpt-oss-120b,qwen/qwen3.8-27b")
        .split(",")
        .map((s) => s.trim())
        .filter((s) => s && s !== "qwen/qwen3-32b"),
    jwksUri: overrides.jwksUri ?? process.env.JWKS_URI ?? "",
    jwtIssuer: overrides.jwtIssuer ?? process.env.JWT_ISSUER ?? "",
    jwtAudience: overrides.jwtAudience ?? process.env.JWT_AUDIENCE ?? "",
    playIntegrityEnabled: overrides.playIntegrityEnabled ?? process.env.PLAY_INTEGRITY_ENABLED === "true",
    maxPerMinute: Number(overrides.maxPerMinute ?? process.env.RATE_LIMIT_MAX_PER_MIN ?? 12),
    dailyQuota: Number(overrides.dailyQuota ?? process.env.DAILY_QUOTA_PER_USER ?? 100),
    maxImageBytes: Number(overrides.maxImageBytes ?? process.env.MAX_IMAGE_BYTES ?? 1_500_000),
    fetchImpl: overrides.fetchImpl ?? fetch
  };

  const app = express();
  app.disable("x-powered-by");
  app.use(express.json({ limit: "2.5mb" }));

  // Public minimal liveness probe (no secrets or user info exposed)
  app.get("/health", (_req, res) => {
    res.json({ status: "ok", retentionPolicy: "zero_retention_in_memory" });
  });

  const requireAuth = overrides.authMiddleware ?? createAuthMiddleware(config);
  const enforceQuota = createQuotaLimiter({
    maxPerMinute: config.maxPerMinute,
    dailyQuota: config.dailyQuota
  });

  // Server-side model availability + fallback check (called by BBAIC Android Settings)
  app.get("/api/v1/models/status", requireAuth, enforceQuota, async (req, res) => {
    if (!config.groqApiKey) {
      return res.status(503).json({ error: "groq_not_configured", message: "Server GROQ_API_KEY missing." });
    }
    const requested = String(req.query.primaryModel || config.primaryModel).trim();
    if (requested === "qwen/qwen3-32b") {
      return res.json({
        activePrimaryModel: config.primaryModel,
        activeFallbackModel: config.optionalTextModel,
        availableModels: [],
        requestedAvailable: false,
        authMode: config.playIntegrityEnabled ? "jwt_and_play_integrity" : "jwt_oidc",
        retentionPolicy: "zero_retention_in_memory"
      });
    }

    try {
      const availableModels = await fetchAvailableGroqModels({
        groqBaseUrl: config.groqBaseUrl,
        apiKey: config.groqApiKey,
        fetchImpl: config.fetchImpl
      });
      const resolved = resolveModelWithFallback({
        requestedModel: requested,
        availableModels,
        fallbacks: config.fallbackModels
      });

      res.json({
        activePrimaryModel: resolved.activeModel,
        activeFallbackModel: resolved.fallbackModel,
        availableModels,
        requestedAvailable: resolved.requestedAvailable,
        authMode: config.playIntegrityEnabled ? "jwt_and_play_integrity" : "jwt_oidc",
        retentionPolicy: "zero_retention_in_memory"
      });
    } catch {
      res.status(502).json({ error: "upstream_unavailable", message: "Unable to verify Groq model list." });
    }
  });

  // Opt-in AI Photographer endpoint (Phases 6–7): validates consent, strips EXIF, never retains images
  app.post("/api/v1/analyze", requireAuth, enforceQuota, async (req, res) => {
    if (!config.groqApiKey) {
      return res.status(503).json({ error: "groq_not_configured", message: "Server GROQ_API_KEY missing." });
    }

    const parsed = AnalyzeRequestSchema.safeParse(req.body);
    if (!parsed.success) {
      return res.status(400).json({ error: "invalid_request", message: "Invalid payload or missing user consent." });
    }

    const rawBuffer = Buffer.from(parsed.data.imageBase64, "base64");
    if (rawBuffer.length > config.maxImageBytes) {
      return res.status(413).json({ error: "image_too_large", message: "Image exceeds configured byte limit." });
    }

    const strippedBuffer = stripJpegMetadataSegments(rawBuffer);
    if (!strippedBuffer) {
      return res.status(400).json({ error: "unsupported_image", message: "Expected a valid JPEG image payload." });
    }

    try {
      const availableModels = await fetchAvailableGroqModels({
        groqBaseUrl: config.groqBaseUrl,
        apiKey: config.groqApiKey,
        fetchImpl: config.fetchImpl
      });
      const requestedModel = parsed.data.modelId || config.primaryModel;
      const resolved = resolveModelWithFallback({
        requestedModel,
        availableModels,
        fallbacks: config.fallbackModels
      });

      const sanitizedBase64 = strippedBuffer.toString("base64");
      const upstreamRes = await config.fetchImpl(`${config.groqBaseUrl.replace(/\/$/, "")}/chat/completions`, {
        method: "POST",
        headers: {
          "Content-Type": "application/json",
          Authorization: `Bearer ${config.groqApiKey}`
        },
        body: JSON.stringify({
          model: resolved.activeModel,
          response_format: { type: "json_object" },
          messages: [
            {
              role: "user",
              content: [
                { type: "text", text: parsed.data.prompt },
                { type: "image_url", image_url: { url: `data:image/jpeg;base64,${sanitizedBase64}` } }
              ]
            }
          ]
        })
      });

      if (upstreamRes.status === 429) {
        return res.status(429).json({ error: "upstream_rate_limited", message: "Groq rate limit reached." });
      }
      if (!upstreamRes.ok) {
        return res.status(502).json({ error: "upstream_error", message: "Groq analysis request failed." });
      }

      const data = await upstreamRes.json();
      res.json({
        modelUsed: resolved.activeModel,
        fallbackTriggered: !resolved.requestedAvailable,
        analysis: data.choices?.[0]?.message?.content ?? null
      });
    } catch {
      res.status(502).json({ error: "upstream_error", message: "Unable to complete analysis request." });
    }
  });

  return app;
}

if (import.meta.url === `file://${process.argv[1]}`) {
  const port = Number(process.env.PORT || 8787);
  createApp().listen(port, () => {
    console.log(`BBAIC Groq Proxy listening on port ${port} (terminate TLS/HTTPS at reverse proxy in production).`);
  });
}

const MODEL_CACHE_TTL_MS = 5 * 60 * 1000;

let cachedModels = null;
let cachedAt = 0;

/**
 * Fetches live active model IDs from Groq's official /models endpoint with TTL caching.
 * Explicitly blocks shut-down qwen/qwen3-32b.
 */
export async function fetchAvailableGroqModels({ groqBaseUrl, apiKey, fetchImpl = fetch }) {
  const now = Date.now();
  if (cachedModels && now - cachedAt < MODEL_CACHE_TTL_MS) {
    return cachedModels;
  }

  const controller = new AbortController();
  const timeout = setTimeout(() => controller.abort(), 8000);

  try {
    const res = await fetchImpl(`${groqBaseUrl.replace(/\/$/, "")}/models`, {
      method: "GET",
      headers: { Authorization: `Bearer ${apiKey}` },
      signal: controller.signal
    });

    if (!res.ok) {
      throw new Error(`Groq models check returned HTTP ${res.status}`);
    }
    const payload = await res.json();
    const ids = (payload.data || [])
      .map((m) => m?.id)
      .filter((id) => typeof id === "string" && id !== "qwen/qwen3-32b");

    cachedModels = ids;
    cachedAt = now;
    return ids;
  } finally {
    clearTimeout(timeout);
  }
}

export function resolveModelWithFallback({ requestedModel, availableModels, fallbacks }) {
  if (availableModels.includes(requestedModel)) {
    return {
      requestedAvailable: true,
      activeModel: requestedModel,
      fallbackModel: fallbacks.find((m) => m !== requestedModel && availableModels.includes(m)) || null
    };
  }
  const fallback = fallbacks.find((m) => availableModels.includes(m)) || null;
  return {
    requestedAvailable: false,
    activeModel: fallback || requestedModel,
    fallbackModel: fallback
  };
}

export function resetModelCacheForTests() {
  cachedModels = null;
  cachedAt = 0;
}

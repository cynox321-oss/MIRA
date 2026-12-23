const FREE_TEXT_MODELS = [
  "gemini-3.8-flash",
  "gemini-3.5-flash-lite"
];

const SYSTEM_INSTRUCTION = `You are MIRA, a helpful personal AI assistant. Be accurate, clear, practical, and friendly. If you are unsure, say so. Do not claim to have performed actions on the user's device unless an integrated tool confirms success.`;

function json(data, status = 200, origin = "*") {
  return new Response(JSON.stringify(data), {
    status,
    headers: {
      "content-type": "application/json; charset=utf-8",
      "cache-control": "no-store",
      "access-control-allow-origin": origin,
      "access-control-allow-methods": "GET, POST, OPTIONS",
      "access-control-allow-headers": "Content-Type"
    }
  });
}

function getOrigin(request, env) {
  const configured = env.CORS_ORIGIN || "*";
  const origin = request.headers.get("Origin");
  if (configured === "*" || !origin || origin === configured) return configured;
  return configured;
}

export default {
  async fetch(request, env) {
    const origin = getOrigin(request, env);
    if (request.method === "OPTIONS") {
      return new Response(null, {
        status: 204,
        headers: {
          "access-control-allow-origin": origin,
          "access-control-allow-methods": "GET, POST, OPTIONS",
          "access-control-allow-headers": "Content-Type",
          "access-control-max-age": "86400"
        }
      });
    }

    const url = new URL(request.url);
    if (request.method === "GET" && url.pathname === "/health") {
      return json({
        service: "MIRA AI API",
        status: "ok",
        provider: "Google Gemini API",
        mode: "free-tier-only",
        models: FREE_TEXT_MODELS
      }, 200, origin);
    }

    if (request.method !== "POST" || url.pathname !== "/chat") {
      return json({ error: "Not found" }, 404, origin);
    }

    if (!env.GEMINI_API_KEY) {
      return json({ error: "Gemini API key is not configured on the backend." }, 503, origin);
    }

    let body;
    try {
      body = await request.json();
    } catch {
      return json({ error: "Request body must be valid JSON." }, 400, origin);
    }

    const incoming = Array.isArray(body.messages) ? body.messages : [];
    if (incoming.length === 0 || incoming.length > 20) {
      return json({ error: "Send between 1 and 20 conversation messages." }, 400, origin);
    }

    const contents = [];
    for (const item of incoming) {
      if (!item || !["user", "assistant"].includes(item.role) || typeof item.content !== "string") {
        return json({ error: "Each message needs a user/assistant role and text content." }, 400, origin);
      }
      const content = item.content.trim().slice(0, 6000);
      if (!content) continue;
      contents.push({
        role: item.role === "assistant" ? "model" : "user",
        parts: [{ text: content }]
      });
    }

    if (!contents.length || contents[contents.length - 1].role !== "user") {
      return json({ error: "The latest message must be from the user." }, 400, origin);
    }

    let lastFailure = null;
    for (const model of FREE_TEXT_MODELS) {
      let upstream;
      try {
        upstream = await fetch(
          `https://generativelanguage.googleapis.com/v1beta/models/${model}:generateContent`,
          {
            method: "POST",
            headers: {
              "content-type": "application/json",
              "x-goog-api-key": env.GEMINI_API_KEY
            },
            body: JSON.stringify({
              systemInstruction: { parts: [{ text: SYSTEM_INSTRUCTION }] },
              contents,
              generationConfig: {
                temperature: 0.7,
                maxOutputTokens: 1024
              }
            })
          }
        );
      } catch {
        return json({ error: "Could not reach Google's Gemini API. Please try again." }, 502, origin);
      }

      const raw = await upstream.text();
      let result = {};
      try { result = raw ? JSON.parse(raw) : {}; } catch { /* handled below */ }

      if (upstream.ok) {
        const reply = result.candidates?.[0]?.content?.parts
          ?.map(part => part.text || "")
          .join("")
          .trim();

        if (!reply) {
          lastFailure = { model, status: 502, message: "Gemini returned an empty response." };
          continue;
        }

        return json({
          reply,
          model,
          fallbackUsed: model !== FREE_TEXT_MODELS[0]
        }, 200, origin);
      }

      const message = result.error?.message || `Gemini request failed with HTTP ${upstream.status}.`;
      lastFailure = { model, status: upstream.status, message };

      // Only move to another model for model-specific quota/capacity or availability errors.
      if ([404, 429, 503].includes(upstream.status)) continue;

      // 400/401/403 and other errors are not treated as quota failover.
      return json({
        error: message,
        model,
        status: upstream.status
      }, upstream.status === 429 ? 429 : 502, origin);
    }

    return json({
      error: "All configured free Gemini models are currently unavailable or rate-limited. Please try again later.",
      modelsTried: FREE_TEXT_MODELS,
      lastStatus: lastFailure?.status || null
    }, 429, origin);
  }
};

import test from "node:test";
import assert from "node:assert/strict";
import { stripJpegMetadataSegments } from "../src/security.js";
import { resolveModelWithFallback } from "../src/models.js";

test("stripJpegMetadataSegments removes APP1 EXIF segment while keeping SOI/SOS", () => {
  // Minimal JPEG: SOI + APP1(Exif) + DQT/SOS + EOF
  const soi = Buffer.from([0xff, 0xd8]);
  const app1Payload = Buffer.from("Exif\0\0GPSDATA123");
  const app1Len = Buffer.alloc(2);
  app1Len.writeUInt16BE(app1Payload.length + 2, 0);
  const app1 = Buffer.concat([Buffer.from([0xff, 0xe1]), app1Len, app1Payload]);
  const sos = Buffer.from([0xff, 0xda, 0x00, 0x08, 0x01, 0x02, 0x03, 0xff, 0xd9]);

  const input = Buffer.concat([soi, app1, sos]);
  const stripped = stripJpegMetadataSegments(input);

  assert.ok(stripped);
  assert.equal(stripped.includes(Buffer.from("GPSDATA123")), false);
  assert.equal(stripped[0], 0xff);
  assert.equal(stripped[1], 0xd8);
});

test("stripJpegMetadataSegments rejects non-JPEG bytes", () => {
  const png = Buffer.from([0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a]);
  assert.equal(stripJpegMetadataSegments(png), null);
});

test("resolveModelWithFallback selects active primary or configured fallback", () => {
  const res1 = resolveModelWithFallback({
    requestedModel: "qwen/qwen3.8-27b",
    availableModels: ["qwen/qwen3.8-27b", "openai/gpt-oss-120b"],
    fallbacks: ["openai/gpt-oss-120b"]
  });
  assert.equal(res1.requestedAvailable, true);
  assert.equal(res1.activeModel, "qwen/qwen3.8-27b");

  const res2 = resolveModelWithFallback({
    requestedModel: "qwen/qwen3.6-27b",
    availableModels: ["openai/gpt-oss-120b"],
    fallbacks: ["openai/gpt-oss-120b", "qwen/qwen3.8-27b"]
  });
  assert.equal(res2.requestedAvailable, false);
  assert.equal(res2.activeModel, "openai/gpt-oss-120b");
});

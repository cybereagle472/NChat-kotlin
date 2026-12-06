import type { Env } from '../types';
import { decodeExact, SPKI_BYTES } from './input';

/**
 * Common envelope handling for the remaining E2EE surfaces (profile, status,
 * poll, calls SFrame). Each envelope is a JSON string produced by the
 * client's Double Ratchet (same format as 1:1 and group messages) — the server
 * cannot read it, only stores and serves it to the intended recipient after
 * checking that the recipient is allowed to see the object (friend, group
 * member, call participant, etc.).
 *
 * Validation here is intentionally strict but generic: size, base64 shape,
 * and identity key check. Specific audience checks live in the route.
 */

const MAX_ENVELOPE_CHARS = 16 * 1024; // 16KB, same as sealed message envelope
const MAX_ENVELOPES_PER_REQUEST = 100;

/**
 * Validate a single envelope's shape. Every failure is 400, never 500, so
 * a client bug does not look like a server outage. Throws on failure.
 */
export function validateEnvelope(
  envelope: unknown,
  recipientIdentityKey: unknown,
): { envelope: string; recipientIdentity: string } {
  if (typeof envelope !== 'string' || !envelope || envelope.length > MAX_ENVELOPE_CHARS) {
    throw new Error('Invalid envelope');
  }
  // Must be JSON with at least the fields the Double Ratchet produces; a cheap
  // parse check catches most malformed uploads before they hit storage.
  try {
    const parsed = JSON.parse(envelope);
    if (!parsed || typeof parsed !== 'object' || Array.isArray(parsed)) {
      throw new Error('Invalid envelope JSON');
    }
    // Envelope must be within storage budget even when re-encoded.
    if (JSON.stringify(parsed).length > MAX_ENVELOPE_CHARS) {
      throw new Error('Envelope too large');
    }
  } catch (e) {
    if ((e as Error).message.includes('Envelope too')) throw e;
    throw new Error('Envelope must be JSON');
  }
  const recipientIdentity = decodeExact(recipientIdentityKey, SPKI_BYTES);
  if (!recipientIdentity) {
    throw new Error('recipient_identity_key must be P-256 SPKI (91 bytes)');
  }
  return { envelope, recipientIdentity: recipientIdentityKey as string };
}

export function validateEnvelopeList(
  keys: unknown,
): Array<{ recipient_id: string; envelope: string; recipient_identity_key: string }> {
  if (!Array.isArray(keys) || keys.length === 0 || keys.length > MAX_ENVELOPES_PER_REQUEST) {
    throw new Error(`keys must be an array of 1..${MAX_ENVELOPES_PER_REQUEST}`);
  }
  const result: Array<{ recipient_id: string; envelope: string; recipient_identity_key: string }> = [];
  const seen = new Set<string>();
  for (const entry of keys) {
    if (!entry || typeof entry !== 'object' || Array.isArray(entry)) {
      throw new Error('Each key entry must be an object');
    }
    const rec = entry as Record<string, unknown>;
    const recipientId = rec.recipient_id;
    const envelope = rec.envelope;
    const recipientIdentityKey = rec.recipient_identity_key;
    if (typeof recipientId !== 'string' || !recipientId) {
      throw new Error('recipient_id is required');
    }
    if (seen.has(recipientId)) {
      throw new Error('Duplicate recipient_id');
    }
    seen.add(recipientId);
    const validated = validateEnvelope(envelope, recipientIdentityKey);
    result.push({
      recipient_id: recipientId,
      envelope: validated.envelope,
      recipient_identity_key: validated.recipientIdentity,
    });
  }
  return result;
}

/**
 * Common helpers for E2EE key envelope tables.
 * Each table has (owner_id|status_id|poll_id|call_id, recipient_id) PK and
 * stores envelope + recipient_identity_key.
 * This helper checks whether the underlying table exists (migration 0017) —
 * on a server before 0017, return 503 with e2ee_unavailable, not 500.
 */
export async function e2eeTableExists(env: Env, table: string): Promise<boolean> {
  try {
    await env.DB.prepare(`SELECT 1 FROM ${table} LIMIT 1`).first();
    return true;
  } catch (e) {
    const msg = String(e).toLowerCase();
    if (msg.includes('no such table')) return false;
    throw e;
  }
}

export function e2eeUnavailableResponse(c: { json: (body: unknown, status?: number) => Response }) {
  return c.json({ error: 'End-to-end encryption is not available on this server yet', code: 'e2ee_unavailable' }, 503);
}

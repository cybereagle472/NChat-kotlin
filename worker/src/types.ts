export interface Env {
  DB: D1Database;
  MEDIA: R2Bucket;
  /** Daily database dumps (nchat-backups) — see src/lib/backup.ts. */
  BACKUPS: R2Bucket;
  REALTIME: DurableObjectNamespace;
  JWT_SECRET: string;
  PUBLIC_API_URL: string;
  VAPID_PUBLIC_KEY?: string;
  VAPID_PRIVATE_KEY?: string;
  // Cloudflare Realtime TURN key (https://dash.cloudflare.com/?to=/:account/calls).
  // Optional — calls still work without it (free public STUN + a free
  // public TURN fallback are used instead), but a real TURN relay is
  // needed for calls to reliably connect when both people are on
  // different networks/behind restrictive NATs.
  CF_TURN_KEY_ID?: string;
  CF_TURN_KEY_API_TOKEN?: string;
  // Cloudflare Realtime SFU (group calls beyond a mesh). Optional: without these the server says
  // "mesh" and the app keeps using direct peer connections, so nothing breaks when they are unset.
  CF_REALTIME_APP_ID?: string;
  CF_REALTIME_APP_SECRET?: string;
  // Shared secret set once in Cloudflare Worker Secrets and GitHub Actions Secrets
  // to authorize publishing signed Android release APKs to R2 (/updates/release/*).
  RELEASE_UPLOAD_SECRET?: string;
}

export type Variables = {
  userId: string;
};

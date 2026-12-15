// Google sign-in for Drive appData sync.
//
// Web: Google Identity Services token client (popup, no refresh token; the
// access token lasts about an hour and is cached in sessionStorage).
//
// Native (Capacitor Android without Google Play services): OAuth 2.0
// Authorization Code + PKCE in the system browser, redirecting back to
// `com.bobbywriter.app:/oauth2redirect`. Google only allows custom-scheme
// redirects for "iOS" OAuth clients, so on native `configure()` must get the
// client id of an OAuth client of type iOS whose bundle id is
// `com.bobbywriter.app` (no client secret is used). The Android app must also
// register an intent filter for that scheme so the redirect reaches onAppUrl.

import { isNative, onAppUrl, openExternal } from "../native";
import { DRIVE_APPDATA_SCOPE } from "./drive";

export const GSI_SCRIPT = "https://accounts.google.com/gsi/client";
export const NATIVE_REDIRECT_URI = "com.bobbywriter.app:/oauth2redirect";
const AUTH_URL = "https://accounts.google.com/o/oauth2/v2/auth";
const TOKEN_URL = "https://oauth2.googleapis.com/token";
const REVOKE_URL = "https://oauth2.googleapis.com/revoke";

const SESSION_KEY = "bobbywriter.auth.token"; // sessionStorage: access token
const REFRESH_KEY = "bobbywriter.auth.refresh"; // localStorage: native refresh token
const EXPIRY_MARGIN_MS = 60_000;
const NATIVE_TIMEOUT_MS = 5 * 60_000;

/** Thrown by getToken(false) when the user has to sign in interactively. */
export class AuthRequiredError extends Error {
  constructor(message = "Sign in to Google to sync") {
    super(message);
    this.name = "AuthRequiredError";
  }
}

interface CachedToken {
  accessToken: string;
  expiresAt: number;
}

interface TokenJson {
  access_token?: string;
  expires_in?: number | string;
  refresh_token?: string;
  error?: string;
  error_description?: string;
}

// The slice of the GIS API we use.
interface GsiTokenClient {
  requestAccessToken(o?: { prompt?: string }): void;
}
interface GsiOAuth2 {
  initTokenClient(cfg: {
    client_id: string;
    scope: string;
    callback: (r: TokenJson) => void;
    error_callback?: (e: { type?: string; message?: string }) => void;
  }): GsiTokenClient;
  revoke(token: string, done?: () => void): void;
}
const gsi = () => (globalThis as { google?: { accounts?: { oauth2?: GsiOAuth2 } } }).google?.accounts?.oauth2;

export class GoogleAuth {
  private clientId = "";
  private cached: CachedToken | null = null;
  private inflight: Promise<string> | null = null;
  private gsiLoad: Promise<void> | null = null;
  private listening = false;
  private pending: { state: string; resolve: (url: string) => void; reject: (e: Error) => void } | null = null;
  private readonly fetchFn: typeof fetch;
  private readonly SESSION_KEY: string;
  private readonly REFRESH_KEY: string;

  /** keySuffix keeps each space's tokens apart (one Google account per space). */
  constructor(opts: { fetch?: typeof fetch; keySuffix?: string } = {}) {
    this.fetchFn = opts.fetch ?? ((...a) => globalThis.fetch(...a));
    this.SESSION_KEY = SESSION_KEY + (opts.keySuffix ?? "");
    this.REFRESH_KEY = REFRESH_KEY + (opts.keySuffix ?? "");
  }

  configure(clientId: string): void {
    this.clientId = clientId;
  }

  /** True when a usable access token or (native) a refresh token is held. */
  isSignedIn(): boolean {
    return this.validCached() !== null || (isNative() && !!storage("local")?.getItem(this.REFRESH_KEY));
  }

  /**
   * Returns a valid access token. With interactive=false it never shows UI and
   * throws AuthRequiredError instead; call it with true from a user gesture.
   */
  getToken(interactive: boolean): Promise<string> {
    const cached = this.validCached();
    if (cached) return Promise.resolve(cached.accessToken);
    // Share one request between concurrent callers.
    this.inflight ??= this.fetchToken(interactive).finally(() => (this.inflight = null));
    return this.inflight;
  }

  /** For DriveClient: `fresh` (after a 401) drops the cached token first. */
  tokenProvider(): (fresh?: boolean) => Promise<string> {
    return (fresh) => {
      if (fresh) this.forget();
      return this.getToken(false);
    };
  }

  async signOut(): Promise<void> {
    const token = this.cached?.accessToken;
    const refresh = storage("local")?.getItem(this.REFRESH_KEY);
    this.forget();
    storage("local")?.removeItem(this.REFRESH_KEY);
    // Best-effort revocation; signing out locally must not depend on it.
    const revoke = refresh ?? token;
    if (revoke) {
      const g = gsi();
      if (g && !refresh) g.revoke(revoke);
      else await this.fetchFn(`${REVOKE_URL}?token=${encodeURIComponent(revoke)}`, { method: "POST" }).catch(() => undefined);
    }
  }

  // ---- cache ----

  private validCached(): CachedToken | null {
    if (!this.cached) {
      const raw = storage("session")?.getItem(this.SESSION_KEY);
      if (raw) {
        try {
          this.cached = JSON.parse(raw) as CachedToken;
        } catch {
          /* ignore a corrupt entry */
        }
      }
    }
    if (this.cached && this.cached.expiresAt - EXPIRY_MARGIN_MS > Date.now()) return this.cached;
    return null;
  }

  private remember(r: TokenJson): string {
    if (!r.access_token) throw new Error(r.error_description || r.error || "Google sign-in returned no access token");
    this.cached = { accessToken: r.access_token, expiresAt: Date.now() + Number(r.expires_in ?? 3600) * 1000 };
    storage("session")?.setItem(this.SESSION_KEY, JSON.stringify(this.cached));
    return r.access_token;
  }

  private forget(): void {
    this.cached = null;
    storage("session")?.removeItem(this.SESSION_KEY);
  }

  private async fetchToken(interactive: boolean): Promise<string> {
    if (!this.clientId) throw new Error("GoogleAuth.configure(clientId) has not been called");
    return isNative() ? this.nativeToken(interactive) : this.webToken(interactive);
  }

  // ---- web (GIS) ----

  private async webToken(interactive: boolean): Promise<string> {
    // GIS has no silent refresh without a popup, which browsers block outside a gesture.
    if (!interactive) throw new AuthRequiredError();
    await this.loadGsi();
    const oauth2 = gsi();
    if (!oauth2) throw new Error("Google sign-in library failed to load");
    const resp = await new Promise<TokenJson>((resolve, reject) => {
      const client = oauth2.initTokenClient({
        client_id: this.clientId,
        scope: DRIVE_APPDATA_SCOPE,
        callback: resolve,
        error_callback: (e) => reject(new Error(e.message || `Google sign-in failed (${e.type ?? "unknown"})`)),
      });
      // Always let the user pick: each space signs in with its own account.
      client.requestAccessToken({ prompt: "select_account" });
    });
    return this.remember(resp);
  }

  private loadGsi(): Promise<void> {
    if (gsi()) return Promise.resolve();
    this.gsiLoad ??= new Promise<void>((resolve, reject) => {
      const s = document.createElement("script");
      s.src = GSI_SCRIPT;
      s.async = true;
      s.onload = () => resolve();
      s.onerror = () => {
        this.gsiLoad = null; // allow a retry later (e.g. when back online)
        reject(new Error("Could not load Google sign-in (offline?)"));
      };
      document.head.appendChild(s);
    });
    return this.gsiLoad;
  }

  // ---- native (Authorization Code + PKCE) ----

  private async nativeToken(interactive: boolean): Promise<string> {
    const refresh = storage("local")?.getItem(this.REFRESH_KEY);
    if (refresh) {
      const r = await this.tokenRequest({ grant_type: "refresh_token", refresh_token: refresh, client_id: this.clientId });
      if (r.access_token) return this.remember(r);
      if (r.error === "invalid_grant") storage("local")?.removeItem(this.REFRESH_KEY); // revoked or expired
      else throw new Error(`Google token refresh failed: ${r.error_description || r.error || "unknown error"}`);
    }
    if (!interactive) throw new AuthRequiredError();

    const verifier = base64url(crypto.getRandomValues(new Uint8Array(48)));
    const challenge = base64url(new Uint8Array(await crypto.subtle.digest("SHA-256", new TextEncoder().encode(verifier))));
    const state = base64url(crypto.getRandomValues(new Uint8Array(16)));
    const url = `${AUTH_URL}?${new URLSearchParams({
      client_id: this.clientId,
      redirect_uri: NATIVE_REDIRECT_URI,
      response_type: "code",
      scope: DRIVE_APPDATA_SCOPE,
      code_challenge: challenge,
      code_challenge_method: "S256",
      state,
      prompt: "select_account",
    })}`;

    const redirect = await this.awaitRedirect(state, () => openExternal(url));
    const params = new URL(redirect).searchParams;
    if (params.get("error")) throw new Error(`Google sign-in was cancelled or failed: ${params.get("error")}`);
    const code = params.get("code");
    if (!code) throw new Error("Google sign-in returned no authorization code");

    const r = await this.tokenRequest({
      grant_type: "authorization_code",
      code,
      code_verifier: verifier,
      client_id: this.clientId,
      redirect_uri: NATIVE_REDIRECT_URI,
    });
    if (r.refresh_token) storage("local")?.setItem(this.REFRESH_KEY, r.refresh_token);
    return this.remember(r);
  }

  /** Opens the browser and resolves with the redirect URL matching `state`. */
  private awaitRedirect(state: string, open: () => Promise<void>): Promise<string> {
    if (!this.listening) {
      this.listening = true;
      onAppUrl((url) => {
        if (!url.startsWith(NATIVE_REDIRECT_URI) || !this.pending) return;
        if (new URL(url).searchParams.get("state") !== this.pending.state) return; // stale or forged
        this.pending.resolve(url);
      });
    }
    this.pending?.reject(new Error("Superseded by a newer sign-in attempt"));
    return new Promise<string>((resolve, reject) => {
      const timer = setTimeout(() => done(() => reject(new Error("Google sign-in timed out"))), NATIVE_TIMEOUT_MS);
      const done = (f: () => void) => {
        clearTimeout(timer);
        this.pending = null;
        f();
      };
      this.pending = { state, resolve: (u) => done(() => resolve(u)), reject: (e) => done(() => reject(e)) };
      open().catch((e: unknown) => this.pending?.reject(e instanceof Error ? e : new Error(String(e))));
    });
  }

  private async tokenRequest(params: Record<string, string>): Promise<TokenJson> {
    const res = await this.fetchFn(TOKEN_URL, {
      method: "POST",
      headers: { "Content-Type": "application/x-www-form-urlencoded" },
      body: new URLSearchParams(params).toString(),
    });
    const json = (await res.json().catch(() => ({}))) as TokenJson;
    if (!res.ok && !json.error) json.error = `http_${res.status}`;
    return json;
  }
}

function base64url(bytes: Uint8Array): string {
  let s = "";
  for (const b of bytes) s += String.fromCharCode(b);
  return btoa(s).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
}

/** Web Storage, or null where it is missing or blocked (private mode, tests). */
function storage(which: "local" | "session"): Storage | null {
  try {
    return (which === "local" ? globalThis.localStorage : globalThis.sessionStorage) ?? null;
  } catch {
    return null;
  }
}

import { DriveAccountSession } from '../types';

const DRIVE_SESSION_KEY = 'rss_mm_drive_session_v1';
const DRIVE_TOKEN_KEYS = [
  'rss_mm_drive_token_v1',
  'rss_mm_drive_access_token',
  'rss_mm_gdrive_token',
  'gdrive_access_token',
  'google_drive_token',
];

const EMPTY_SESSION: DriveAccountSession = {
  connected: false,
  email: null,
  name: null,
  pictureUrl: null,
  connectedAt: null,
  lastSyncedAt: null,
};

/**
 * Manages Google Drive authentication session separately from local ledger data.
 * Signing out strictly clears Drive session/tokens ONLY — it never deletes Drive files,
 * local transactions, wallets, backups, or unrelated sync settings.
 */
export class DriveSessionService {
  public static getSession(): DriveAccountSession {
    try {
      const raw = localStorage.getItem(DRIVE_SESSION_KEY);
      if (!raw) return EMPTY_SESSION;
      const parsed = JSON.parse(raw);
      if (!parsed || typeof parsed !== 'object') return EMPTY_SESSION;
      return {
        connected: Boolean(parsed.connected && parsed.email),
        email: parsed.email || null,
        name: parsed.name || null,
        pictureUrl: parsed.pictureUrl || null,
        connectedAt: parsed.connectedAt || null,
        lastSyncedAt: parsed.lastSyncedAt || null,
      };
    } catch {
      return EMPTY_SESSION;
    }
  }

  public static getStoredAccessToken(): string | null {
    for (const key of DRIVE_TOKEN_KEYS) {
      try {
        const val = sessionStorage.getItem(key) || localStorage.getItem(key);
        if (val) return val;
      } catch {}
    }
    return null;
  }

  public static saveSession(session: DriveAccountSession, accessToken?: string): void {
    try {
      localStorage.setItem(DRIVE_SESSION_KEY, JSON.stringify(session));
      if (accessToken) {
        sessionStorage.setItem(DRIVE_TOKEN_KEYS[0], accessToken);
      }
    } catch {}
  }

  public static hasOAuthConfig(): boolean {
    const clientId = (import.meta as any).env?.VITE_GOOGLE_CLIENT_ID;
    return typeof clientId === 'string' && clientId.trim().length > 0;
  }

  /**
   * Disconnect Google Drive account and securely clear stored Drive tokens/sessions.
   * Attempts OAuth token revocation if a live token exists.
   * Never touches Drive files, local ledger data, backups, Firebase, or Neon.
   */
  public static async disconnectGoogleDrive(): Promise<DriveAccountSession> {
    const token = this.getStoredAccessToken();

    // Best-effort real OAuth token revocation
    if (token) {
      try {
        await fetch(
          `https://oauth2.googleapis.com/revoke?token=${encodeURIComponent(token)}`,
          {
            method: 'POST',
            headers: { 'Content-Type': 'application/x-www-form-urlencoded' },
          }
        );
      } catch {
        // Proceed with local token cleanup even if offline
      }
    }

    // Clear ONLY Google Drive auth tokens & session keys
    try {
      localStorage.removeItem(DRIVE_SESSION_KEY);
      sessionStorage.removeItem(DRIVE_SESSION_KEY);
      for (const key of DRIVE_TOKEN_KEYS) {
        localStorage.removeItem(key);
        sessionStorage.removeItem(key);
      }
    } catch {}

    return EMPTY_SESSION;
  }

  /**
   * Initiates Google Identity Services OAuth account selection flow when
   * VITE_GOOGLE_CLIENT_ID is configured in the environment.
   */
  public static async connectWithGoogleOAuth(): Promise<{
    success: boolean;
    session?: DriveAccountSession;
    error?: string;
  }> {
    const clientId = (import.meta as any).env?.VITE_GOOGLE_CLIENT_ID;
    if (!clientId || typeof clientId !== 'string' || !clientId.trim()) {
      return {
        success: false,
        error:
          'Google Drive OAuth Client ID (VITE_GOOGLE_CLIENT_ID) is not configured in this web build. Existing Auto Sync preferences remain preserved.',
      };
    }

    const googleObj = (window as any).google;
    if (!googleObj?.accounts?.oauth2?.initTokenClient) {
      // Load Google Identity Services script dynamically
      try {
        await new Promise<void>((resolve, reject) => {
          const existing = document.querySelector('script[data-gis="true"]');
          if (existing) {
            existing.addEventListener('load', () => resolve(), { once: true });
            existing.addEventListener('error', () => reject(new Error('Failed to load Google Sign-In script.')), { once: true });
            return;
          }
          const script = document.createElement('script');
          script.src = 'https://accounts.google.com/gsi/client';
          script.async = true;
          script.defer = true;
          script.dataset.gis = 'true';
          script.onload = () => resolve();
          script.onerror = () => reject(new Error('Failed to load Google Sign-In script.'));
          document.head.appendChild(script);
        });
      } catch (err: any) {
        return { success: false, error: err?.message || 'Unable to load Google Identity Services.' };
      }
    }

    return new Promise((resolve) => {
      try {
        const gis = (window as any).google.accounts.oauth2;
        const client = gis.initTokenClient({
          client_id: clientId.trim(),
          scope: 'https://www.googleapis.com/auth/drive.file https://www.googleapis.com/auth/userinfo.email https://www.googleapis.com/auth/userinfo.profile',
          prompt: 'select_account',
          callback: async (response: any) => {
            if (response?.error || !response?.access_token) {
              resolve({
                success: false,
                error: response?.error_description || response?.error || 'Google sign-in was cancelled.',
              });
              return;
            }

            try {
              const infoRes = await fetch('https://www.googleapis.com/oauth2/v3/userinfo', {
                headers: { Authorization: `Bearer ${response.access_token}` },
              });
              if (!infoRes.ok) {
                throw new Error('Could not verify Google account profile.');
              }
              const profile = await infoRes.json();
              const session: DriveAccountSession = {
                connected: true,
                email: profile.email || null,
                name: profile.name || profile.email || 'Google Account',
                pictureUrl: profile.picture || null,
                connectedAt: Date.now(),
                lastSyncedAt: null,
              };
              this.saveSession(session, response.access_token);
              resolve({ success: true, session });
            } catch (err: any) {
              resolve({ success: false, error: err?.message || 'Failed to read Google account info.' });
            }
          },
        });
        client.requestAccessToken();
      } catch (err: any) {
        resolve({ success: false, error: err?.message || 'Google OAuth initialization failed.' });
      }
    });
  }
}

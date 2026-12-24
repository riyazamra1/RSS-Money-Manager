import { SettingsState } from '../types';
import { AppStorage } from './storage';

const SALT = 'rss_money_mgr_salt_2026';

export async function hashPin(pin: string): Promise<string> {
  const encoder = new TextEncoder();
  const data = encoder.encode(SALT + pin);
  const hashBuffer = await crypto.subtle.digest('SHA-256', data);
  const hashArray = Array.from(new Uint8Array(hashBuffer));
  return hashArray.map((b) => b.toString(16).padStart(2, '0')).join('');
}

export class SecurityService {
  private static lastActiveTimestamp: number = Date.now();
  private static isSessionUnlocked: boolean = false;

  public static recordActivity(): void {
    this.lastActiveTimestamp = Date.now();
  }

  public static markUnlocked(): void {
    this.isSessionUnlocked = true;
    this.lastActiveTimestamp = Date.now();
  }

  public static lockSession(): void {
    this.isSessionUnlocked = false;
  }

  public static shouldShowLockScreen(settings: SettingsState): boolean {
    if (!settings.pinLockEnabled || !settings.pinHash) {
      return false;
    }
    if (!this.isSessionUnlocked) {
      return true;
    }
    const interval = settings.lockIntervalMillis || 0;
    if (interval === 0) {
      // "Immediately" lock when returning or re-rendering after visibility change
      return false; // handled on visibility change
    }
    const elapsed = Date.now() - this.lastActiveTimestamp;
    return elapsed >= interval;
  }

  public static async verifyPin(enteredPin: string, storedHash: string | null): Promise<boolean> {
    if (!storedHash) return false;
    const computed = await hashPin(enteredPin);
    return computed === storedHash;
  }

  public static async setPin(newPin: string): Promise<string> {
    const hash = await hashPin(newPin);
    const settings = AppStorage.getSettings();
    settings.pinLockEnabled = true;
    settings.pinHash = hash;
    settings.pinLength = newPin.length;
    AppStorage.saveSettings(settings);
    this.markUnlocked();
    return hash;
  }

  public static disablePin(): void {
    const settings = AppStorage.getSettings();
    settings.pinLockEnabled = false;
    settings.pinHash = null;
    settings.biometricEnabled = false;
    AppStorage.saveSettings(settings);
    this.markUnlocked();
  }
}

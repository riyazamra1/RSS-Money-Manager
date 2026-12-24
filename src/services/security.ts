import { SettingsState } from '../types';
import { AppStorage } from './storage';

export class SecurityService {
  private static lastActivityMillis: number = Date.now();
  private static unlockedInSession: boolean = false;

  public static async hashPin(pin: string): Promise<string> {
    const encoder = new TextEncoder();
    const data = encoder.encode(`rss_mm_pin_v1:${pin}`);
    const hashBuffer = await crypto.subtle.digest('SHA-256', data);
    const hashArray = Array.from(new Uint8Array(hashBuffer));
    return hashArray.map((b) => b.toString(16).padStart(2, '0')).join('');
  }

  public static recordActivity(): void {
    this.lastActivityMillis = Date.now();
  }

  public static markUnlocked(): void {
    this.unlockedInSession = true;
    this.lastActivityMillis = Date.now();
  }

  public static shouldShowLockScreen(settings: SettingsState): boolean {
    if (!settings.pinLockEnabled || !settings.pinHash) {
      return false;
    }
    if (!this.unlockedInSession) {
      return true;
    }
    const elapsed = Date.now() - this.lastActivityMillis;
    return elapsed >= (settings.lockIntervalMillis || 0);
  }

  public static async setPin(pin: string): Promise<void> {
    const pinHash = await this.hashPin(pin);
    const current = AppStorage.getSettings();
    const updated: SettingsState = {
      ...current,
      pinLockEnabled: true,
      pinHash,
      pinLength: pin.length,
    };
    AppStorage.saveSettings(updated);
    this.markUnlocked();
  }

  public static disablePin(): void {
    const current = AppStorage.getSettings();
    const updated: SettingsState = {
      ...current,
      pinLockEnabled: false,
      pinHash: null,
      biometricEnabled: false,
    };
    AppStorage.saveSettings(updated);
    this.unlockedInSession = true;
  }

  public static async verifyPin(pin: string, storedPinHash: string | null): Promise<boolean> {
    if (!storedPinHash) return false;
    const candidate = await this.hashPin(pin);
    return candidate === storedPinHash;
  }
}

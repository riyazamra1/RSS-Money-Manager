import { SmartMemoryEntry, Transaction } from '../types';

const STORAGE_KEY = 'rss_money_manager_smart_memory_v1';

export class SmartMemoryService {
  private memory: Map<string, SmartMemoryEntry> = new Map();

  constructor() {
    this.load();
  }

  public normalize(input: string): string {
    if (!input) return '';
    return input
      .trim()
      .toLowerCase()
      // Strip emojis and punctuation, keeping letters, digits, and spaces
      .replace(/[^\p{L}\p{Nd}\s]/gu, '')
      .replace(/\s+/g, ' ')
      .trim();
  }

  public learn(description: string, category: string, unitAmountMinor: number = 0): void {
    const norm = this.normalize(description);
    const cleanCat = category.trim();
    const hasValidCategory = cleanCat !== '' && cleanCat.toLowerCase() !== 'uncategorized';
    if (!norm || (!hasValidCategory && unitAmountMinor <= 0)) {
      return;
    }

    const resolvedCategory = hasValidCategory ? cleanCat : 'Other';
    const existing = this.memory.get(norm);
    const now = Date.now();

    if (existing) {
      if (hasValidCategory) {
        if (existing.category.toLowerCase() === resolvedCategory.toLowerCase()) {
          existing.usageCount++;
          existing.lastUsedMillis = now;
        } else {
          // Correction by user
          existing.category = resolvedCategory;
          existing.usageCount = Math.max(1, Math.floor(existing.usageCount / 2)) + 1;
          existing.lastUsedMillis = now;
        }
      } else {
        existing.usageCount++;
        existing.lastUsedMillis = now;
      }
      if (unitAmountMinor > 0) {
        existing.lastUnitAmountMinor = unitAmountMinor;
      }
    } else {
      this.memory.set(norm, {
        normalizedKey: norm,
        sampleDescription: description.trim(),
        category: resolvedCategory,
        usageCount: 1,
        lastUsedMillis: now,
        lastUnitAmountMinor: Math.max(0, unitAmountMinor),
        lastTotalAmountMinor: unitAmountMinor,
        transactionType: '',
        lastCount: 1,
        wallet: '',
        memo: '',
        recurring: false,
        itemsJson: '[]',
        walletSplitsJson: '',
        currencyCode: 'LKR',
        exchangeRateToLkrScaled: 100000000,
      });
    }

    this.save();
  }

  public learnTransaction(transaction: Transaction): void {
    if (transaction.type === 'Transfer') return;
    const unitMinor = transaction.unitMinor > 0 ? transaction.unitMinor : transaction.amount;
    this.learn(transaction.description, transaction.category, unitMinor);

    const norm = this.normalize(transaction.description);
    const entry = this.memory.get(norm);
    if (entry) {
      entry.lastTotalAmountMinor = transaction.amount;
      entry.transactionType = transaction.type;
      entry.lastCount = Math.max(1, transaction.count);
      entry.wallet = transaction.wallet;
      entry.memo = transaction.memo;
      entry.recurring = transaction.recurring;
      entry.itemsJson = transaction.itemsJson;
      entry.walletSplitsJson = transaction.walletSplitsJson;
      entry.currencyCode = transaction.currencyCode;
      entry.exchangeRateToLkrScaled = transaction.exchangeRateToLkrScaled;
      entry.lastUsedMillis = transaction.date;
      this.save();
    }
  }

  public suggest(description: string): SmartMemoryEntry | null {
    const norm = this.normalize(description);
    if (!norm) return null;

    // 1. Exact match
    const exact = this.memory.get(norm);
    if (exact) return exact;

    // 2. Substring / Prefix match
    const entries = Array.from(this.memory.values());
    const candidates = entries.filter(
      (e) => norm.includes(e.normalizedKey) || e.normalizedKey.includes(norm)
    );
    if (candidates.length > 0) {
      candidates.sort((a, b) => b.usageCount - a.usageCount || b.lastUsedMillis - a.lastUsedMillis);
      return candidates[0];
    }

    // 3. Token match
    const tokens = norm.split(/\s+/).filter((t) => t.length >= 3);
    for (const token of tokens) {
      const tokenMatches = entries.filter((e) => e.normalizedKey.includes(token));
      if (tokenMatches.length > 0) {
        tokenMatches.sort((a, b) => b.usageCount - a.usageCount);
        return tokenMatches[0];
      }
    }

    return null;
  }

  public suggestCategory(description: string): string | null {
    return this.suggest(description)?.category || null;
  }

  public suggestAmountMinor(description: string): number | null {
    const norm = this.normalize(description);
    if (!norm) return null;

    const exact = this.memory.get(norm);
    if (exact && exact.lastUnitAmountMinor > 0) {
      return exact.lastUnitAmountMinor;
    }

    if (norm.length < 3) return null;

    const entries = Array.from(this.memory.values());
    const prefixCandidates = entries.filter(
      (e) =>
        e.lastUnitAmountMinor > 0 &&
        (e.normalizedKey.startsWith(norm) || norm.startsWith(e.normalizedKey))
    );
    if (prefixCandidates.length > 0) {
      prefixCandidates.sort((a, b) => b.usageCount - a.usageCount || b.lastUsedMillis - a.lastUsedMillis);
      return prefixCandidates[0].lastUnitAmountMinor;
    }

    return null;
  }

  public getAll(): SmartMemoryEntry[] {
    return Array.from(this.memory.values()).sort(
      (a, b) => b.usageCount - a.usageCount || b.lastUsedMillis - a.lastUsedMillis
    );
  }

  public remove(key: string): void {
    this.memory.delete(key);
    this.save();
  }

  public clear(): void {
    this.memory.clear();
    this.save();
  }

  private load(): void {
    try {
      const raw = localStorage.getItem(STORAGE_KEY);
      if (raw) {
        const arr = JSON.parse(raw);
        if (Array.isArray(arr)) {
          this.memory.clear();
          arr.forEach((item) => {
            if (item && item.normalizedKey) {
              this.memory.set(item.normalizedKey, item);
            }
          });
        }
      }
    } catch (e) {
      console.warn('Failed to load Smart Memory from localStorage', e);
    }
  }

  private save(): void {
    try {
      const arr = Array.from(this.memory.values());
      localStorage.setItem(STORAGE_KEY, JSON.stringify(arr));
    } catch (e) {
      console.warn('Failed to save Smart Memory to localStorage', e);
    }
  }
}

export const smartMemory = new SmartMemoryService();

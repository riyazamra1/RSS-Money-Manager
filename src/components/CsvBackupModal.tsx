import React, { useState } from 'react';
import { Transaction, Wallet, Category, CurrencyInfo } from '../types';
import { AppStorage } from '../services/storage';
import {
  buildCategoryEntities,
  buildWalletEntities,
  classifyCsvKind,
  combineRecoveryCsvFiles,
  CsvBackupKind,
  CsvImportPreview,
  isJsonLikeFile,
  parseTransactionCsv,
} from '../utils/csvBackupImporter';
import {
  X,
  Download,
  Upload,
  FileSpreadsheet,
  ShieldCheck,
  AlertCircle,
  CheckCircle2,
  Files,
} from 'lucide-react';

interface CsvBackupModalProps {
  isOpen: boolean;
  onClose: () => void;
  transactions: Transaction[];
  wallets: Wallet[];
  categories: Category[];
  currency: CurrencyInfo;
  onDataRestored: () => void;
}

interface StagedCsvFiles {
  transactions?: { name: string; content: string };
  categories?: { name: string; content: string };
  wallets?: { name: string; content: string };
}

export const CsvBackupModal: React.FC<CsvBackupModalProps> = ({
  isOpen,
  onClose,
  transactions,
  wallets,
  categories,
  currency,
  onDataRestored,
}) => {
  const [statusMessage, setStatusMessage] = useState<string>('');
  const [statusType, setStatusType] = useState<'success' | 'error' | 'info'>('info');
  const [busy, setBusy] = useState<boolean>(false);
  const [stagedCsv, setStagedCsv] = useState<StagedCsvFiles>({});
  const [pendingPreview, setPendingPreview] = useState<CsvImportPreview | null>(null);

  if (!isOpen) return null;

  const formatBackupSize = (bytes: number): string => {
    if (bytes < 1024) return `${bytes} B`;
    if (bytes < 1024 * 1024) return `${(bytes / 1024).toFixed(1)} KB`;
    return `${(bytes / (1024 * 1024)).toFixed(2)} MB`;
  };

  const triggerDownload = (filename: string, content: string | Uint8Array, mimeType: string) => {
    const part: BlobPart = content instanceof Uint8Array ? new Uint8Array(content) : content;
    const blob = new Blob([part], { type: mimeType });
    const url = URL.createObjectURL(blob);
    const link = document.createElement('a');
    link.href = url;
    link.download = filename;
    document.body.appendChild(link);
    link.click();
    document.body.removeChild(link);
    URL.revokeObjectURL(url);
  };

  const resetCsvStaging = () => {
    setStagedCsv({});
    setPendingPreview(null);
  };

  const handleExportJson = async () => {
    setBusy(true);
    try {
      const backupBytes = await AppStorage.createBackupFileBytes();
      const stamp = new Date().toISOString().slice(0, 10);
      triggerDownload(`rss-money-manager-backup-${stamp}.rmm`, backupBytes, 'application/octet-stream');
      setStatusType('success');
      setStatusMessage(`Backup (.rmm, ${formatBackupSize(backupBytes.byteLength)}) downloaded successfully.`);
    } catch (e: any) {
      setStatusType('error');
      setStatusMessage(e?.message || 'Failed to create backup file.');
    } finally {
      setBusy(false);
    }
  };

  const handleExportCsv = () => {
    try {
      const csv = AppStorage.exportTransactionsCsv(transactions, currency);
      const stamp = new Date().toISOString().slice(0, 10);
      triggerDownload(`rss-transactions-${stamp}.csv`, csv, 'text/csv;charset=utf-8;');
      setStatusType('success');
      setStatusMessage(`Exported ${transactions.length} transactions to CSV.`);
    } catch (e: any) {
      setStatusType('error');
      setStatusMessage(e?.message || 'Failed to export CSV.');
    }
  };

  const applyPendingCsvImport = (replaceExisting: boolean) => {
    if (!pendingPreview || !pendingPreview.isValid) return;
    setBusy(true);
    try {
      const existingTx = AppStorage.getTransactions();
      const existingWallets = AppStorage.getWallets();
      const existingCats = AppStorage.getCategories();

      const finalTx = replaceExisting ? pendingPreview.transactions : [...pendingPreview.transactions, ...existingTx];
      const { wallets: finalWallets, addedCount: addedWallets } = buildWalletEntities(
        pendingPreview,
        existingWallets,
        replaceExisting,
        currency.code
      );
      const { categories: finalCategories, addedCount: addedCats } = buildCategoryEntities(
        pendingPreview,
        existingCats,
        replaceExisting
      );

      AppStorage.saveTransactions(finalTx);
      AppStorage.saveWallets(finalWallets);
      AppStorage.saveCategories(finalCategories);

      setStatusType('success');
      setStatusMessage(
        replaceExisting
          ? `Restored ${pendingPreview.transactions.length} transactions, ${finalWallets.length} wallets, and ${finalCategories.length} categories.`
          : `Merged ${pendingPreview.transactions.length} transactions (+${addedWallets} wallets, +${addedCats} categories).`
      );
      resetCsvStaging();
      onDataRestored();
    } catch (err: any) {
      setStatusType('error');
      setStatusMessage(err?.message || 'Could not apply CSV restore.');
    } finally {
      setBusy(false);
    }
  };

  const handleRestoreFiles = async (e: React.ChangeEvent<HTMLInputElement>) => {
    const fileList = e.target.files;
    if (!fileList || fileList.length === 0) return;
    const files = Array.from(fileList);
    setBusy(true);
    try {
      // Single JSON / .rmm backup restore (supports gzip-compressed and legacy JSON .rmm)
      if (files.length === 1) {
        const file = files[0];
        const headBytes = new Uint8Array(await file.slice(0, 32).arrayBuffer());
        const isGzip = headBytes.length >= 2 && headBytes[0] === 0x1f && headBytes[1] === 0x8b;
        const headText = isGzip ? '' : new TextDecoder().decode(headBytes).trimStart();
        if (
          isGzip ||
          headText.startsWith('RMMENC1:') ||
          isJsonLikeFile(file.name, headText)
        ) {
          resetCsvStaging();
          const res = await AppStorage.restoreBackupFile(file);
          if (res.success) {
            setStatusType('success');
            setStatusMessage(res.message);
            onDataRestored();
          } else {
            setStatusType('error');
            setStatusMessage(res.message);
          }
          return;
        }
      }

      // Multi-file or single CSV restore (supports staging 1-by-1 or selecting all 3 at once)
      const nextStaged: StagedCsvFiles = { ...stagedCsv };
      const unrecognized: string[] = [];

      for (const file of files) {
        const raw = await file.text();
        const kind: CsvBackupKind = classifyCsvKind(raw);
        if (kind === 'transactions') {
          nextStaged.transactions = { name: file.name, content: raw };
        } else if (kind === 'categories') {
          nextStaged.categories = { name: file.name, content: raw };
        } else if (kind === 'wallets') {
          nextStaged.wallets = { name: file.name, content: raw };
        } else {
          unrecognized.push(file.name);
        }
      }

      setStagedCsv(nextStaged);

      if (unrecognized.length > 0 && !nextStaged.transactions && !nextStaged.categories && !nextStaged.wallets) {
        setPendingPreview(null);
        setStatusType('error');
        setStatusMessage(
          `Could not recognize "${unrecognized.join(', ')}". Select a .rmm/.json backup or CSV exports for Transactions, Categories, and Wallets.`
        );
        return;
      }

      // All 3 CSV exports staged -> validate combined set!
      if (nextStaged.transactions && nextStaged.categories && nextStaged.wallets) {
        const combined = combineRecoveryCsvFiles(
          nextStaged.transactions.content,
          nextStaged.categories.content,
          nextStaged.wallets.content,
          currency.code
        );
        if (!combined.isValid) {
          setPendingPreview(null);
          setStatusType('error');
          setStatusMessage(combined.message);
        } else {
          setPendingPreview(combined);
          setStatusType('info');
          setStatusMessage(combined.message);
        }
        return;
      }

      // Standalone Transactions CSV selected (allow 1-click import OR adding companion CSVs)
      if (nextStaged.transactions) {
        const txPreview = parseTransactionCsv(nextStaged.transactions.content, currency.code);
        if (!txPreview.isValid) {
          setPendingPreview(null);
          setStatusType('error');
          setStatusMessage(txPreview.message);
        } else {
          setPendingPreview(txPreview);
          const missing: string[] = [];
          if (!nextStaged.categories) missing.push('Categories');
          if (!nextStaged.wallets) missing.push('Wallets');
          setStatusType('info');
          setStatusMessage(
            `${txPreview.message} You can restore now, or also select ${missing.join(' and ')} CSV.`
          );
        }
        return;
      }

      // Only Categories and/or Wallets selected so far
      setPendingPreview(null);
      const selected: string[] = [];
      const missing: string[] = [];
      if (nextStaged.transactions) selected.push('Transactions'); else missing.push('Transactions');
      if (nextStaged.categories) selected.push('Categories'); else missing.push('Categories');
      if (nextStaged.wallets) selected.push('Wallets'); else missing.push('Wallets');
      setStatusType('info');
      setStatusMessage(
        `Added ${selected.join(' & ')} CSV (${selected.length}/3). Select the missing ${missing.join(' and ')} CSV file${missing.length > 1 ? 's' : ''}.`
      );
    } catch (err: any) {
      setStatusType('error');
      setStatusMessage(err?.message || 'Failed to read selected file(s).');
    } finally {
      setBusy(false);
      e.target.value = '';
    }
  };

  const hasAnyStaged = Boolean(stagedCsv.transactions || stagedCsv.categories || stagedCsv.wallets);
  const stagedCount = [stagedCsv.transactions, stagedCsv.categories, stagedCsv.wallets].filter(Boolean).length;

  return (
    <div className="fixed inset-0 z-50 bg-slate-950/70 backdrop-blur-xs flex items-center justify-center p-3 animate-in fade-in">
      <div className="bg-white dark:bg-slate-900 w-full max-w-lg max-h-[92dvh] overflow-y-auto rounded-2xl border border-slate-200 dark:border-slate-800 shadow-2xl">
        <div className="p-4 border-b border-slate-200 dark:border-slate-800 flex items-center justify-between bg-slate-50 dark:bg-slate-800/50 sticky top-0 z-10">
          <h3 className="font-bold text-sm sm:text-base text-slate-900 dark:text-slate-100 flex items-center gap-2">
            <ShieldCheck className="w-4 h-4 text-amber-500" />
            <span>Backup, Restore & CSV Export</span>
          </h3>
          <button
            type="button"
            onClick={onClose}
            className="p-1 rounded-lg text-slate-400 hover:text-slate-600 dark:hover:text-slate-200"
          >
            <X className="w-5 h-5" />
          </button>
        </div>

        <div className="p-5 space-y-4 text-xs sm:text-sm">
          {/* Ledger Summary */}
          <div className="grid grid-cols-3 gap-2.5 text-center">
            <div className="p-2.5 rounded-xl bg-slate-50 dark:bg-slate-800/60 border border-slate-200/70 dark:border-slate-700/60">
              <div className="text-[11px] text-slate-400">Transactions</div>
              <div className="font-extrabold text-slate-900 dark:text-slate-100 tabular-nums">
                {transactions.length}
              </div>
            </div>
            <div className="p-2.5 rounded-xl bg-slate-50 dark:bg-slate-800/60 border border-slate-200/70 dark:border-slate-700/60">
              <div className="text-[11px] text-slate-400">Wallets</div>
              <div className="font-extrabold text-slate-900 dark:text-slate-100 tabular-nums">
                {wallets.length}
              </div>
            </div>
            <div className="p-2.5 rounded-xl bg-slate-50 dark:bg-slate-800/60 border border-slate-200/70 dark:border-slate-700/60">
              <div className="text-[11px] text-slate-400">Categories</div>
              <div className="font-extrabold text-slate-900 dark:text-slate-100 tabular-nums">
                {categories.length}
              </div>
            </div>
          </div>

          {statusMessage && (
            <div
              className={`p-3 rounded-xl border text-xs font-semibold flex items-start gap-2 ${
                statusType === 'success'
                  ? 'bg-emerald-50 dark:bg-emerald-950/40 border-emerald-200 dark:border-emerald-900 text-emerald-700 dark:text-emerald-300'
                  : statusType === 'error'
                  ? 'bg-rose-50 dark:bg-rose-950/40 border-rose-200 dark:border-rose-900 text-rose-700 dark:text-rose-300'
                  : 'bg-blue-50 dark:bg-blue-950/40 border-blue-200 dark:border-blue-900 text-blue-700 dark:text-blue-300'
              }`}
            >
              {statusType === 'success' ? (
                <CheckCircle2 className="w-4 h-4 shrink-0 mt-0.5" />
              ) : (
                <AlertCircle className="w-4 h-4 shrink-0 mt-0.5" />
              )}
              <span>{statusMessage}</span>
            </div>
          )}

          {/* Export Full Backup */}
          <div className="p-4 rounded-xl border border-slate-200 dark:border-slate-800 flex items-center justify-between gap-3">
            <div>
              <div className="font-bold text-slate-900 dark:text-slate-100 text-xs sm:text-sm">
                Full Ledger Backup (.rmm)
              </div>
              <div className="text-[11px] text-slate-400 mt-0.5">
                Versioned snapshot with SHA-256 integrity checksum
              </div>
            </div>
            <button
              type="button"
              disabled={busy}
              onClick={handleExportJson}
              className="flex items-center gap-1.5 px-3.5 py-2 bg-amber-400 hover:bg-amber-300 text-slate-950 font-bold rounded-xl text-xs shrink-0 disabled:opacity-50"
            >
              <Download className="w-4 h-4" />
              <span>Download</span>
            </button>
          </div>

          {/* Export CSV */}
          <div className="p-4 rounded-xl border border-slate-200 dark:border-slate-800 flex items-center justify-between gap-3">
            <div>
              <div className="font-bold text-slate-900 dark:text-slate-100 text-xs sm:text-sm">
                Spreadsheet Export (.csv)
              </div>
              <div className="text-[11px] text-slate-400 mt-0.5">
                Compatible with Excel, Google Sheets, and accounting tools
              </div>
            </div>
            <button
              type="button"
              onClick={handleExportCsv}
              className="flex items-center gap-1.5 px-3.5 py-2 bg-slate-100 dark:bg-slate-800 hover:bg-slate-200 dark:hover:bg-slate-700 text-slate-800 dark:text-slate-200 font-bold rounded-xl text-xs shrink-0"
            >
              <FileSpreadsheet className="w-4 h-4 text-emerald-500" />
              <span>Export CSV</span>
            </button>
          </div>

          {/* Restore Backup (Multi-file CSV + .rmm/.json) */}
          <div className="p-4 rounded-xl border border-slate-200 dark:border-slate-800 space-y-3">
            <div className="flex items-center justify-between gap-3">
              <div>
                <div className="font-bold text-slate-900 dark:text-slate-100 text-xs sm:text-sm flex items-center gap-1.5">
                  <Files className="w-4 h-4 text-violet-500" />
                  <span>Restore From Backup</span>
                </div>
                <div className="text-[11px] text-slate-400 mt-0.5">
                  Select a .rmm/.json backup or up to 3 CSV files (Transactions, Categories, Wallets) together or one by one
                </div>
              </div>
              <label className="flex items-center gap-1.5 px-3.5 py-2 bg-slate-900 dark:bg-slate-700 hover:opacity-90 text-white font-bold rounded-xl text-xs cursor-pointer shrink-0">
                <Upload className="w-4 h-4" />
                <span>{hasAnyStaged ? 'Add Files' : 'Select Files'}</span>
                <input
                  type="file"
                  multiple
                  accept=".rmm,.json,.csv,.cvs,.txt,application/json,text/csv,text/plain"
                  onChange={handleRestoreFiles}
                  className="hidden"
                />
              </label>
            </div>

            {hasAnyStaged && (
              <div className="space-y-2 pt-2 border-t border-slate-100 dark:border-slate-800">
                <div className="flex items-center justify-between text-[11px] font-bold text-slate-500 dark:text-slate-400">
                  <span>CSV FILES SELECTED ({stagedCount}/3)</span>
                  <button
                    type="button"
                    onClick={() => {
                      resetCsvStaging();
                      setStatusMessage('');
                    }}
                    className="text-rose-500 hover:underline"
                  >
                    Clear
                  </button>
                </div>
                <div className="grid grid-cols-1 gap-1.5 text-[11px]">
                  {[
                    { key: 'transactions', label: 'Transactions CSV', item: stagedCsv.transactions },
                    { key: 'categories', label: 'Categories CSV', item: stagedCsv.categories },
                    { key: 'wallets', label: 'Wallets CSV', item: stagedCsv.wallets },
                  ].map((slot) => (
                    <div
                      key={slot.key}
                      className={`flex items-center justify-between px-2.5 py-1.5 rounded-lg border ${
                        slot.item
                          ? 'bg-emerald-50/70 dark:bg-emerald-950/30 border-emerald-200 dark:border-emerald-900 text-emerald-800 dark:text-emerald-300'
                          : 'bg-slate-50 dark:bg-slate-800/50 border-slate-200 dark:border-slate-700 text-slate-400'
                      }`}
                    >
                      <span className="font-semibold">{slot.label}</span>
                      <span className="truncate max-w-[190px]">{slot.item ? slot.item.name : 'Not selected'}</span>
                    </div>
                  ))}
                </div>
              </div>
            )}

            {pendingPreview && pendingPreview.isValid && (
              <div className="flex items-center justify-end gap-2 pt-2 border-t border-slate-100 dark:border-slate-800">
                <button
                  type="button"
                  disabled={busy}
                  onClick={() => applyPendingCsvImport(false)}
                  className="px-3.5 py-2 rounded-xl border border-slate-300 dark:border-slate-700 bg-white dark:bg-slate-800 text-slate-800 dark:text-slate-100 font-bold text-xs hover:bg-slate-50 dark:hover:bg-slate-700 disabled:opacity-50"
                >
                  Merge
                </button>
                <button
                  type="button"
                  disabled={busy}
                  onClick={() => applyPendingCsvImport(true)}
                  className="px-3.5 py-2 rounded-xl bg-emerald-600 hover:bg-emerald-500 text-white font-bold text-xs disabled:opacity-50"
                >
                  Replace All
                </button>
              </div>
            )}
          </div>
        </div>
      </div>
    </div>
  );
};

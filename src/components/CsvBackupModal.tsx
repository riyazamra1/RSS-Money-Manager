import React, { useState } from 'react';
import { Transaction, Wallet, Category, CurrencyInfo } from '../types';
import { AppStorage } from '../services/storage';
import {
  buildCategoryEntities,
  buildWalletEntities,
  classifyCsvKind,
  combineMultipleCsvFiles,
  CsvBackupKind,
  CsvImportPreview,
  isJsonLikeFile,
  StagedCsvFileEntry,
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
  Trash2,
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
  const [stagedFiles, setStagedFiles] = useState<StagedCsvFileEntry[]>([]);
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
    setStagedFiles([]);
    setPendingPreview(null);
  };

  const recomputePreview = (files: StagedCsvFileEntry[], skippedNames: string[] = []) => {
    if (files.length === 0) {
      setPendingPreview(null);
      if (skippedNames.length > 0) {
        setStatusType('error');
        setStatusMessage(
          `Could not recognize "${skippedNames.join(', ')}". Select a .rmm/.json backup or CSV exports for Transactions, Categories, or Wallets.`
        );
      } else {
        setStatusMessage('');
      }
      return;
    }

    const combined = combineMultipleCsvFiles(files, currency.code);
    if (!combined.isValid) {
      setPendingPreview(null);
      setStatusType('error');
      setStatusMessage(combined.message);
    } else {
      setPendingPreview(combined);
      setStatusType('info');
      const skipSuffix = skippedNames.length > 0 ? ` (Skipped unrecognized: ${skippedNames.join(', ')})` : '';
      setStatusMessage(`${combined.message}${skipSuffix}`);
    }
  };

  const removeStagedFile = (id: string) => {
    const next = stagedFiles.filter((f) => f.id !== id);
    setStagedFiles(next);
    recomputePreview(next);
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

      const replaceTransactions = replaceExisting && pendingPreview.transactions.length > 0;
      const replaceWallets = replaceExisting && (pendingPreview.walletDefinitions.length > 0 || pendingPreview.transactions.length > 0);
      const replaceCategories = replaceExisting && (pendingPreview.categoryDefinitions.length > 0 || pendingPreview.transactions.length > 0);

      const finalTx = replaceTransactions
        ? pendingPreview.transactions
        : [...pendingPreview.transactions, ...existingTx];
      const { wallets: finalWallets, addedCount: addedWallets } = buildWalletEntities(
        pendingPreview,
        existingWallets,
        replaceWallets,
        currency.code
      );
      const { categories: finalCategories, addedCount: addedCats } = buildCategoryEntities(
        pendingPreview,
        existingCats,
        replaceCategories
      );

      AppStorage.saveTransactions(finalTx);
      AppStorage.saveWallets(finalWallets);
      AppStorage.saveCategories(finalCategories);

      const msgParts: string[] = [];
      if (pendingPreview.transactions.length > 0) msgParts.push(`${pendingPreview.transactions.length} transactions`);
      if (addedWallets > 0 || replaceWallets) msgParts.push(`${replaceWallets ? finalWallets.length : `+${addedWallets}`} wallets`);
      if (addedCats > 0 || replaceCategories) msgParts.push(`${replaceCategories ? finalCategories.length : `+${addedCats}`} categories`);

      setStatusType('success');
      setStatusMessage(
        `${replaceExisting ? 'Restored' : 'Merged'} ${msgParts.join(', ') || 'backup data'}.`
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

      // Multi-file or single CSV restore (no file count limit; supports any combination)
      const nextStaged: StagedCsvFileEntry[] = [...stagedFiles];
      const unrecognized: string[] = [];

      for (const file of files) {
        const raw = await file.text();
        const kind: CsvBackupKind = classifyCsvKind(raw);
        if (kind === 'transactions' || kind === 'categories' || kind === 'wallets') {
          nextStaged.push({
            id: `${Date.now()}_${nextStaged.length}_${Math.random().toString(36).slice(2, 7)}`,
            name: file.name,
            kind,
            content: raw,
          });
        } else {
          unrecognized.push(file.name);
        }
      }

      setStagedFiles(nextStaged);
      recomputePreview(nextStaged, unrecognized);
    } catch (err: any) {
      setStatusType('error');
      setStatusMessage(err?.message || 'Failed to read selected file(s).');
    } finally {
      setBusy(false);
      e.target.value = '';
    }
  };

  const hasAnyStaged = stagedFiles.length > 0;
  const kindLabel = (kind: CsvBackupKind) =>
    kind === 'transactions' ? 'Transactions' : kind === 'categories' ? 'Categories' : 'Wallets';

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
                  Select a .rmm/.json backup or one or more CSV files (Transactions, Categories, Wallets — no file count limit)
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
                  <span>CSV FILES SELECTED ({stagedFiles.length})</span>
                  <button
                    type="button"
                    onClick={() => {
                      resetCsvStaging();
                      setStatusMessage('');
                    }}
                    className="text-rose-500 hover:underline"
                  >
                    Clear All
                  </button>
                </div>
                <div className="grid grid-cols-1 gap-1.5 text-[11px] max-h-40 overflow-y-auto pr-0.5">
                  {stagedFiles.map((entry) => (
                    <div
                      key={entry.id}
                      className="flex items-center justify-between gap-2 px-2.5 py-1.5 rounded-lg border bg-emerald-50/70 dark:bg-emerald-950/30 border-emerald-200 dark:border-emerald-900 text-emerald-800 dark:text-emerald-300"
                    >
                      <div className="flex items-center gap-2 min-w-0">
                        <span className="font-bold shrink-0">{kindLabel(entry.kind)}</span>
                        <span className="truncate">{entry.name}</span>
                      </div>
                      <button
                        type="button"
                        onClick={() => removeStagedFile(entry.id)}
                        className="p-0.5 text-emerald-700/70 hover:text-rose-500 dark:text-emerald-300/70 dark:hover:text-rose-400 shrink-0"
                        title="Remove file"
                      >
                        <Trash2 className="w-3.5 h-3.5" />
                      </button>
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

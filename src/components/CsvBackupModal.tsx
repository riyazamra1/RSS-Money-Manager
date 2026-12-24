import React, { useState } from 'react';
import { Transaction, Wallet, Category, CurrencyInfo } from '../types';
import { AppStorage } from '../services/storage';
import {
  X,
  Download,
  Upload,
  FileSpreadsheet,
  ShieldCheck,
  AlertCircle,
  CheckCircle2,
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

  if (!isOpen) return null;

  const triggerDownload = (filename: string, content: string, mimeType: string) => {
    const blob = new Blob([content], { type: mimeType });
    const url = URL.createObjectURL(blob);
    const link = document.createElement('a');
    link.href = url;
    link.download = filename;
    document.body.appendChild(link);
    link.click();
    document.body.removeChild(link);
    URL.revokeObjectURL(url);
  };

  const handleExportJson = async () => {
    setBusy(true);
    try {
      const jsonStr = await AppStorage.createBackupJsonString();
      const stamp = new Date().toISOString().slice(0, 10);
      triggerDownload(`rss-money-manager-backup-${stamp}.rmm`, jsonStr, 'application/json');
      setStatusType('success');
      setStatusMessage('Encrypted-checksum backup (.rmm) downloaded successfully.');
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

  const handleRestoreFile = async (e: React.ChangeEvent<HTMLInputElement>) => {
    const file = e.target.files?.[0];
    if (!file) return;
    setBusy(true);
    try {
      const raw = await file.text();
      const res = await AppStorage.restoreBackupJsonString(raw);
      if (res.success) {
        setStatusType('success');
        setStatusMessage(res.message);
        onDataRestored();
      } else {
        setStatusType('error');
        setStatusMessage(res.message);
      }
    } catch (err: any) {
      setStatusType('error');
      setStatusMessage(err?.message || 'Failed to read backup file.');
    } finally {
      setBusy(false);
      e.target.value = '';
    }
  };

  return (
    <div className="fixed inset-0 z-50 bg-slate-950/70 backdrop-blur-xs flex items-center justify-center p-3 animate-in fade-in">
      <div className="bg-white dark:bg-slate-900 w-full max-w-lg rounded-2xl border border-slate-200 dark:border-slate-800 shadow-2xl overflow-hidden">
        <div className="p-4 border-b border-slate-200 dark:border-slate-800 flex items-center justify-between bg-slate-50 dark:bg-slate-800/50">
          <h3 className="font-bold text-sm sm:text-base text-slate-900 dark:text-slate-100 flex items-center gap-2">
            <ShieldCheck className="w-4 h-4 text-amber-500" />
            <span>Backup, Restore & CSV Export</span>
          </h3>
          <button
            type="button"
            onClick={onClose}
            className="p-1 rounded-lg text-slate-400 hover:text-slate-600"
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
              className={`p-3 rounded-xl border text-xs font-semibold flex items-center gap-2 ${
                statusType === 'success'
                  ? 'bg-emerald-50 dark:bg-emerald-950/40 border-emerald-200 dark:border-emerald-900 text-emerald-700 dark:text-emerald-300'
                  : statusType === 'error'
                  ? 'bg-rose-50 dark:bg-rose-950/40 border-rose-200 dark:border-rose-900 text-rose-700 dark:text-rose-300'
                  : 'bg-slate-50 dark:bg-slate-800 border-slate-200 dark:border-slate-700 text-slate-600 dark:text-slate-300'
              }`}
            >
              {statusType === 'success' ? (
                <CheckCircle2 className="w-4 h-4 shrink-0" />
              ) : (
                <AlertCircle className="w-4 h-4 shrink-0" />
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

          {/* Restore Backup */}
          <div className="p-4 rounded-xl border border-slate-200 dark:border-slate-800 flex items-center justify-between gap-3">
            <div>
              <div className="font-bold text-slate-900 dark:text-slate-100 text-xs sm:text-sm">
                Restore From Backup
              </div>
              <div className="text-[11px] text-slate-400 mt-0.5">
                Select a previously exported .rmm or .json backup file
              </div>
            </div>
            <label className="flex items-center gap-1.5 px-3.5 py-2 bg-slate-900 dark:bg-slate-700 hover:opacity-90 text-white font-bold rounded-xl text-xs cursor-pointer shrink-0">
              <Upload className="w-4 h-4" />
              <span>Select File</span>
              <input
                type="file"
                accept=".rmm,.json,application/json"
                onChange={handleRestoreFile}
                className="hidden"
              />
            </label>
          </div>
        </div>
      </div>
    </div>
  );
};

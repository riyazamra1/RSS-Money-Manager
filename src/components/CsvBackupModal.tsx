import React, { useState } from 'react';
import { Transaction, Wallet, Category, CurrencyInfo } from '../types';
import { AppStorage } from '../services/storage';
import { parseCsvContent, applyCsvImport, CsvPreviewResult } from '../services/csvImporter';
import {
  X,
  Upload,
  Download,
  FileSpreadsheet,
  FileJson,
  CheckCircle2,
  AlertCircle,
  HelpCircle,
  Layers,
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
  const [tab, setTab] = useState<'export' | 'import'>('export');
  const [preview, setPreview] = useState<CsvPreviewResult | null>(null);
  const [replaceMode, setReplaceMode] = useState<boolean>(false);
  const [statusMsg, setStatusMsg] = useState<{ type: 'success' | 'error'; text: string } | null>(null);

  if (!isOpen) return null;

  // Export JSON Backup (.rmm / .json) with SHA-256
  const handleExportJson = async () => {
    try {
      const jsonStr = await AppStorage.createBackupJsonString();
      const blob = new Blob([jsonStr], { type: 'application/json' });
      const url = URL.createObjectURL(blob);
      const a = document.createElement('a');
      const dateStr = new Date().toISOString().replace(/[:.]/g, '-');
      a.href = url;
      a.download = `RSS_Money_Manager_Backup_${dateStr}.rmm`;
      a.click();
      URL.revokeObjectURL(url);
      setStatusMsg({ type: 'success', text: 'Encrypted JSON backup file downloaded successfully!' });
    } catch (e: any) {
      setStatusMsg({ type: 'error', text: e.message || 'Failed to export backup.' });
    }
  };

  // Export CSV
  const handleExportCsv = () => {
    try {
      const csvContent = AppStorage.exportTransactionsCsv(transactions, currency);
      const blob = new Blob([csvContent], { type: 'text/csv;charset=utf-8;' });
      const url = URL.createObjectURL(blob);
      const a = document.createElement('a');
      const dateStr = new Date().toISOString().split('T')[0];
      a.href = url;
      a.download = `RSS_Money_Manager_Transactions_${dateStr}.csv`;
      a.click();
      URL.revokeObjectURL(url);
      setStatusMsg({ type: 'success', text: 'CSV transactions export downloaded successfully!' });
    } catch (e: any) {
      setStatusMsg({ type: 'error', text: e.message || 'Failed to export CSV.' });
    }
  };

  // File Upload (CSV or JSON)
  const handleFileUpload = (e: React.ChangeEvent<HTMLInputElement>) => {
    const file = e.target.files?.[0];
    if (!file) return;

    setStatusMsg(null);
    setPreview(null);

    const reader = new FileReader();
    reader.onload = async (event) => {
      const text = event.target?.result as string;
      if (!text) return;

      if (file.name.endsWith('.rmm') || file.name.endsWith('.json')) {
        // Handle JSON backup restore
        const res = await AppStorage.restoreBackupJsonString(text);
        if (res.success) {
          setStatusMsg({ type: 'success', text: res.message });
          onDataRestored();
        } else {
          setStatusMsg({ type: 'error', text: res.message });
        }
      } else {
        // Handle CSV import preview
        const res = parseCsvContent(text);
        setPreview(res);
        if (!res.isValid) {
          setStatusMsg({ type: 'error', text: res.message });
        }
      }
    };

    reader.readAsText(file);
  };

  // Confirm Apply CSV Import
  const handleConfirmImport = () => {
    if (!preview || !preview.isValid) return;

    try {
      applyCsvImport(preview, replaceMode, wallets, categories, transactions);
      setStatusMsg({
        type: 'success',
        text: `Import completed! Restored ${preview.transactions.length} transactions via ${
          replaceMode ? 'Replace' : 'Merge'
        } mode.`,
      });
      setPreview(null);
      onDataRestored();
    } catch (e: any) {
      setStatusMsg({ type: 'error', text: e.message || 'Import failed.' });
    }
  };

  return (
    <div className="fixed inset-0 z-50 bg-slate-950/70 backdrop-blur-xs flex items-center justify-center p-3 animate-in fade-in">
      <div className="bg-white dark:bg-slate-900 w-full max-w-lg rounded-2xl border border-slate-200 dark:border-slate-800 shadow-2xl overflow-hidden flex flex-col max-h-[90vh]">
        {/* Header */}
        <div className="p-4 border-b border-slate-200 dark:border-slate-800 flex items-center justify-between bg-slate-50 dark:bg-slate-800/50 shrink-0">
          <div className="flex items-center gap-2">
            <FileSpreadsheet className="w-5 h-5 text-amber-500" />
            <h3 className="font-bold text-sm text-slate-900 dark:text-slate-100">
              Backup, Restore & Universal CSV
            </h3>
          </div>
          <button onClick={onClose} className="p-1 rounded-lg text-slate-400 hover:text-slate-600">
            <X className="w-5 h-5" />
          </button>
        </div>

        {/* Tab Switcher */}
        <div className="p-3 bg-slate-100 dark:bg-slate-800/70 flex gap-2 shrink-0">
          <button
            type="button"
            onClick={() => setTab('export')}
            className={`flex-1 py-1.5 rounded-xl font-bold text-xs transition-all flex items-center justify-center gap-1.5 ${
              tab === 'export'
                ? 'bg-white dark:bg-slate-900 text-slate-900 dark:text-slate-100 shadow-xs'
                : 'text-slate-600 dark:text-slate-400'
            }`}
          >
            <Download className="w-3.5 h-3.5" />
            <span>Export Data</span>
          </button>
          <button
            type="button"
            onClick={() => setTab('import')}
            className={`flex-1 py-1.5 rounded-xl font-bold text-xs transition-all flex items-center justify-center gap-1.5 ${
              tab === 'import'
                ? 'bg-white dark:bg-slate-900 text-slate-900 dark:text-slate-100 shadow-xs'
                : 'text-slate-600 dark:text-slate-400'
            }`}
          >
            <Upload className="w-3.5 h-3.5" />
            <span>Import / Restore</span>
          </button>
        </div>

        {/* Body */}
        <div className="p-5 overflow-y-auto space-y-4 text-xs sm:text-sm">
          {statusMsg && (
            <div
              className={`p-3 rounded-xl flex items-start gap-2.5 text-xs font-semibold ${
                statusMsg.type === 'success'
                  ? 'bg-emerald-50 text-emerald-800 dark:bg-emerald-950/40 dark:text-emerald-300 border border-emerald-200 dark:border-emerald-800'
                  : 'bg-rose-50 text-rose-800 dark:bg-rose-950/40 dark:text-rose-300 border border-rose-200 dark:border-rose-800'
              }`}
            >
              {statusMsg.type === 'success' ? (
                <CheckCircle2 className="w-4 h-4 shrink-0 text-emerald-600" />
              ) : (
                <AlertCircle className="w-4 h-4 shrink-0 text-rose-600" />
              )}
              <span>{statusMsg.text}</span>
            </div>
          )}

          {tab === 'export' ? (
            <div className="space-y-4">
              <p className="text-xs text-slate-500">
                Choose an export format to save your complete financial ledger to your device.
              </p>

              {/* JSON / .rmm Card */}
              <div className="p-4 rounded-xl border border-slate-200 dark:border-slate-800 bg-slate-50/50 dark:bg-slate-800/30 flex items-center justify-between gap-3">
                <div className="flex items-center gap-3">
                  <div className="w-10 h-10 rounded-xl bg-amber-500/10 text-amber-600 dark:text-amber-400 flex items-center justify-center shrink-0">
                    <FileJson className="w-5 h-5" />
                  </div>
                  <div>
                    <div className="font-bold text-xs sm:text-sm text-slate-900 dark:text-slate-100">
                      Full App Backup (.rmm / JSON)
                    </div>
                    <div className="text-[11px] text-slate-400">
                      Includes all transactions, wallets, budgets, debts, and settings with SHA-256 checksum.
                    </div>
                  </div>
                </div>

                <button
                  onClick={handleExportJson}
                  className="px-3.5 py-1.5 bg-amber-400 hover:bg-amber-300 text-slate-950 font-bold rounded-xl text-xs shrink-0 transition-colors shadow-xs"
                >
                  Export .rmm
                </button>
              </div>

              {/* CSV Card */}
              <div className="p-4 rounded-xl border border-slate-200 dark:border-slate-800 bg-slate-50/50 dark:bg-slate-800/30 flex items-center justify-between gap-3">
                <div className="flex items-center gap-3">
                  <div className="w-10 h-10 rounded-xl bg-emerald-500/10 text-emerald-600 dark:text-emerald-400 flex items-center justify-center shrink-0">
                    <FileSpreadsheet className="w-5 h-5" />
                  </div>
                  <div>
                    <div className="font-bold text-xs sm:text-sm text-slate-900 dark:text-slate-100">
                      Transactions Spreadsheet (.csv)
                    </div>
                    <div className="text-[11px] text-slate-400">
                      Standard tabular CSV for opening in Excel, Google Sheets, or importing to other money managers.
                    </div>
                  </div>
                </div>

                <button
                  onClick={handleExportCsv}
                  className="px-3.5 py-1.5 bg-emerald-500 hover:bg-emerald-400 text-white font-bold rounded-xl text-xs shrink-0 transition-colors shadow-xs"
                >
                  Export CSV
                </button>
              </div>
            </div>
          ) : (
            <div className="space-y-4">
              <p className="text-xs text-slate-500">
                Select a `.csv`, `.cvs`, `.rmm`, or `.json` file to restore transactions and settings.
              </p>

              {/* File Dropzone / Picker */}
              <label className="border-2 border-dashed border-slate-300 dark:border-slate-700 hover:border-amber-400 rounded-2xl p-6 flex flex-col items-center justify-center gap-2 cursor-pointer transition-colors bg-slate-50/50 dark:bg-slate-800/20">
                <Upload className="w-8 h-8 text-amber-500" />
                <span className="font-bold text-xs text-slate-800 dark:text-slate-200">
                  Click to select backup file
                </span>
                <span className="text-[11px] text-slate-400">
                  Supports .csv, .cvs, .rmm, and .json files
                </span>
                <input
                  type="file"
                  accept=".csv,.cvs,.txt,.json,.rmm"
                  onChange={handleFileUpload}
                  className="hidden"
                />
              </label>

              {/* CSV Preview Section */}
              {preview && preview.isValid && (
                <div className="bg-amber-500/5 dark:bg-amber-500/10 border border-amber-500/30 rounded-2xl p-4 space-y-3">
                  <div className="flex items-center justify-between">
                    <span className="font-bold text-xs text-amber-800 dark:text-amber-300 flex items-center gap-1.5">
                      <Layers className="w-4 h-4" />
                      <span>CSV Preview Verified</span>
                    </span>
                    <span className="text-[11px] text-slate-400">Delimiter: '{preview.delimiter}'</span>
                  </div>

                  <p className="text-xs text-slate-700 dark:text-slate-300 font-medium">
                    {preview.message}
                  </p>

                  {/* Mode Selector: Merge vs Replace */}
                  <div className="pt-2 border-t border-amber-500/20 space-y-2">
                    <label className="text-xs font-bold text-slate-800 dark:text-slate-200 block">
                      Restore Mode:
                    </label>
                    <div className="grid grid-cols-2 gap-2">
                      <button
                        type="button"
                        onClick={() => setReplaceMode(false)}
                        className={`p-2 rounded-xl text-xs font-bold border transition-all text-left ${
                          !replaceMode
                            ? 'bg-amber-400 text-slate-950 border-amber-500 shadow-xs'
                            : 'bg-white dark:bg-slate-900 border-slate-200 dark:border-slate-800 text-slate-600'
                        }`}
                      >
                        <div>Merge Records</div>
                        <div className="text-[10px] font-normal opacity-80">Append to current data</div>
                      </button>

                      <button
                        type="button"
                        onClick={() => setReplaceMode(true)}
                        className={`p-2 rounded-xl text-xs font-bold border transition-all text-left ${
                          replaceMode
                            ? 'bg-rose-500 text-white border-rose-600 shadow-xs'
                            : 'bg-white dark:bg-slate-900 border-slate-200 dark:border-slate-800 text-slate-600'
                        }`}
                      >
                        <div>Replace All</div>
                        <div className="text-[10px] font-normal opacity-80">Overwrites existing ledger</div>
                      </button>
                    </div>
                  </div>

                  <button
                    type="button"
                    onClick={handleConfirmImport}
                    className="w-full py-2.5 bg-amber-400 hover:bg-amber-300 text-slate-950 font-bold rounded-xl text-xs shadow-md transition-all active:scale-95 mt-2"
                  >
                    Confirm & Apply Import ({preview.transactions.length} records)
                  </button>
                </div>
              )}
            </div>
          )}
        </div>
      </div>
    </div>
  );
};

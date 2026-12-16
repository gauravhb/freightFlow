import { createPortal } from 'react-dom';
import { useEffect, useRef, useState, type FormEvent, type ReactNode } from 'react';
import { Icon } from './icons';
import { errMsg } from './api';

/** Badge: tone n (neutral), g (good), a (amber), o (olive), r (red). */
export const Bd = ({ c, children }: { c: string; children: ReactNode }) => <span className={`b ${c}`}>{children}</span>;

// ---------- toast ----------
let pushToast: (m: string) => void = () => {};
export const toast = (m: string) => pushToast(m);

export function Toasts() {
  const [items, setItems] = useState<{ id: number; m: string }[]>([]);
  useEffect(() => {
    let id = 0;
    pushToast = (m) => {
      const k = ++id;
      setItems([{ id: k, m }]);
      setTimeout(() => setItems((x) => x.filter((i) => i.id !== k)), 4200);
    };
  }, []);
  const el = document.getElementById('toast');
  return el ? createPortal(items.map((i) => <div key={i.id} className="ts" role="status">{i.m}</div>), el) : null;
}

// ---------- modal ----------
export function Modal({ title, children, okLabel = 'Save', danger, onOk, onClose }: {
  title: string; children: ReactNode; okLabel?: string; danger?: boolean;
  /** Return false to keep the dialog open. */
  onOk: (f: HTMLFormElement) => Promise<unknown>; onClose: () => void;
}) {
  const [err, setErr] = useState('');
  const [busy, setBusy] = useState(false);
  const ref = useRef<HTMLFormElement>(null);
  useEffect(() => {
    ref.current?.querySelector<HTMLElement>('input,select,textarea')?.focus();
    const k = (e: KeyboardEvent) => e.key === 'Escape' && onClose();
    window.addEventListener('keydown', k);
    return () => window.removeEventListener('keydown', k);
  }, [onClose]);
  const submit = async (e: FormEvent<HTMLFormElement>) => {
    e.preventDefault();
    setBusy(true); setErr('');
    try { if ((await onOk(e.currentTarget)) !== false) onClose(); } catch (x) { setErr(errMsg(x)); } finally { setBusy(false); }
  };
  const el = document.getElementById('modal');
  if (!el) return null;
  return createPortal(
    <div className="mb" onMouseDown={(e) => e.target === e.currentTarget && onClose()}>
      <div className="md" role="dialog" aria-modal="true" aria-label={title}>
        <div className="ch"><h2>{title}</h2><button className="ghost sm" onClick={onClose} aria-label="Close"><Icon n="x" s={16} /></button></div>
        <form ref={ref} onSubmit={submit}>
          {children}
          {err && <p className="err" role="alert">{err}</p>}
          <div className="mf">
            <button type="button" className="sec" onClick={onClose}>Cancel</button>
            <button type="submit" className={danger ? 'red' : ''} disabled={busy}>{busy ? 'Working…' : okLabel}</button>
          </div>
        </form>
      </div>
    </div>, el);
}

export const fv = (f: HTMLFormElement, n: string) => {
  const el = f.elements.namedItem(n) as HTMLInputElement | null;
  return el ? el.value.trim() : '';
};

export const Loading = () => <p className="tiny pad">Loading…</p>;
export const ErrorBox = ({ e }: { e: unknown }) => <p className="err pad" role="alert">{errMsg(e)}</p>;

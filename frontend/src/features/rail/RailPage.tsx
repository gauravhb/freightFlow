import { useState } from 'react';
import { useNavigate, useSearchParams } from 'react-router-dom';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import { api, errMsg } from '../../lib/api';
import { Bd, ErrorBox, Loading, toast } from '../../lib/ui';
import { fc, fdt, fe } from '../../lib/format';
import type { EtRrPreview, TrackerRow } from '../../lib/types';

/** RAIL-008, RAIL-009; RAIL-012 eT-RR upload. */
export function RailPage() {
  const nav = useNavigate();
  const [p, setP] = useSearchParams();
  const f = p.get('status') ?? 'all';
  const [q, setQ] = useState('');
  const list = useQuery({ queryKey: ['tracker'], queryFn: () => api.get<TrackerRow[]>('/api/v1/rail/tracker'), refetchInterval: 60_000 });
  const n = q.toLowerCase().replace(/\s/g, '');
  const base = (list.data ?? []).filter((r) => !n || [r.containerNo, r.ewbNo, r.invoiceNo, r.rrNo, r.fnr].join('').toLowerCase().includes(n));
  const is = (r: TrackerRow, k: string) => k === 'all' || r.status.toLowerCase() === k;
  const rows = base.filter((r) => is(r, f));
  const setF = (k: string) => setP(k === 'all' ? {} : { status: k });
  const [prev, setPrev] = useState<EtRrPreview | null>(null);
  const [upErr, setUpErr] = useState('');
  const upload = async (file: File | undefined) => {
    if (!file) return;
    setUpErr('');
    try {
      const buf = new Uint8Array(await file.arrayBuffer());
      let bin = '';
      for (let i = 0; i < buf.length; i += 0x8000) bin += String.fromCharCode(...buf.subarray(i, i + 0x8000));
      setPrev(await api.post<EtRrPreview>('/api/v1/rail/ett-rr', { fileName: file.name, pdfBase64: btoa(bin) }));
    } catch (e) { setUpErr(errMsg(e)); }
  };
  return (
    <>
      <div className="ph"><div><h1>Rail tracker</h1><p className="sub">Every container on a train, with its latest station report. Upload the eT-RR to link all its containers at once, or enter RR and FNR in a booking's Rail tab.</p></div>
        <div className="acts"><label className="btn">Upload eT-RR<input type="file" accept="application/pdf,.pdf" hidden aria-label="Upload eT-RR PDF"
          onChange={(e) => { upload(e.target.files?.[0]); e.target.value = ''; }} /></label></div></div>
      {upErr && <p className="err" role="alert">{upErr}</p>}
      {prev && <EtRrCard p={prev} onDone={setPrev} onClose={() => setPrev(null)} />}
      <div className="fl" style={{ alignItems: 'center' }}>
        {[['all', 'All'], ['running', 'Running'], ['arrived', 'Arrived']].map(([k, t]) => (
          <button key={k} className={`pill ${f === k ? 'on' : ''}`} onClick={() => setF(k)}>{t} <span className="num">{base.filter((r) => is(r, k)).length}</span></button>
        ))}
        <div style={{ flex: '1 1 240px', maxWidth: 340, marginLeft: 'auto' }}>
          <input aria-label="Search rail tracker" placeholder="Search container, EWB, RR or FNR" value={q} onChange={(e) => setQ(e.target.value)} />
        </div>
      </div>
      <section className="card scroll">
        {list.isPending ? <Loading /> : list.error ? <ErrorBox e={list.error} /> : (
          <table>
            <thead><tr><th>Container</th><th>e-Way Bill</th><th>RR / FNR</th><th>From → To</th><th>Last station</th><th>ETA</th><th>Status</th></tr></thead>
            <tbody>
              {rows.map((r) => {
                const arr = r.status === 'Arrived';
                return (
                  <tr key={r.bookingId} className="click" onClick={() => nav(`/bookings/${r.bookingId}/rail`)}>
                    <td><span className="strong num">{fc(r.containerNo)}</span></td>
                    <td className="num">{fe(r.ewbNo)}<div className="tiny">Inv {r.invoiceNo}</div></td>
                    <td><span className="num">RR {r.rrNo}</span><div className="tiny num">FNR {r.fnr}</div></td>
                    <td>{r.fromStation} → {r.toStation}</td>
                    <td>{r.lastStation ?? r.fromStation}<div className="tiny">{r.lastEventAt ? <span style={{ whiteSpace: 'nowrap' }}>{fdt(r.lastEventAt)}</span> : 'Awaiting first report'}</div></td>
                    <td className="num" style={{ whiteSpace: 'nowrap' }}>{arr || !r.eta ? <span className="tiny">—</span> : fdt(r.eta)}</td>
                    <td>{arr ? <Bd c="g">Arrived</Bd> : <Bd c="o">Running</Bd>}</td>
                  </tr>
                );
              })}
              {!rows.length && <tr><td colSpan={7} className="tiny">No containers on rail match.</td></tr>}
            </tbody>
          </table>
        )}
      </section>
    </>
  );
}

const LINE: Record<string, [string, string]> = {
  MATCHED: ['g', 'Will link'], LINKED: ['g', 'Linked'], ALREADY_LINKED: ['n', 'Already linked'], UNMATCHED: ['a', 'Not matched'],
};

/** RAIL-012: what the eT-RR says, which containers match open bookings; confirm links them and files Part B. */
function EtRrCard({ p, onDone, onClose }: { p: EtRrPreview; onDone: (p: EtRrPreview) => void; onClose: () => void }) {
  const qc = useQueryClient();
  const [fnr, setFnr] = useState('');
  const [busy, setBusy] = useState(false);
  const confirm = async () => {
    setBusy(true);
    try {
      const r = await api.post<EtRrPreview>(`/api/v1/rail/ett-rr/${p.id}/confirm`, p.fnr ? {} : { fnr });
      onDone(r);
      toast(`${r.lines.filter((l) => l.status === 'LINKED').length} containers linked to RR ${r.rrNo}. Part B filed.`);
    } catch (e) { toast(errMsg(e)); } finally { await qc.invalidateQueries(); setBusy(false); }
  };
  return (
    <section className="card" aria-label="eT-RR preview">
      <div className="ch"><h2>eT-RR {p.fileName}</h2><button className="ghost sm" onClick={onClose}>Close</button></div>
      <div className="pad" style={{ display: 'grid', gap: 12 }}>
        <div className="kv">
          <div><small>RR number</small><b className="num">{p.rrNo}</b></div>
          <div><small>FNR</small><b className="num">{p.fnr ?? 'Not on the eT-RR'}</b></div>
          <div><small>From → To</small><b>{p.fromTerminal ?? p.fromCode} → {p.toTerminal ?? p.toCode}</b></div>
          <div><small>RR date</small><b className="num">{p.rrDate || '—'}</b></div>
        </div>
        <p className="tiny strong">{p.matched} matched · {p.alreadyLinked} already linked · {p.unmatched} not matched</p>
        <table>
          <thead><tr><th>Container</th><th>Booking</th><th>Result</th></tr></thead>
          <tbody>
            {p.lines.map((l) => (
              <tr key={l.containerNo} data-status={l.status}>
                <td className="num strong">{fc(l.containerNo)}</td><td className="tiny">{l.bookingNo ?? '—'}</td>
                <td><Bd c={LINE[l.status][0]}>{LINE[l.status][1]}</Bd>{l.reason && <span className="tiny"> {l.reason}</span>}</td>
              </tr>
            ))}
          </tbody>
        </table>
        {!p.confirmed && p.matched > 0 && (
          <div className="fl" style={{ alignItems: 'end' }}>
            {!p.fnr && <label>FNR<input value={fnr} onChange={(e) => setFnr(e.target.value)} inputMode="numeric" placeholder="11 digits" /></label>}
            <button onClick={confirm} disabled={busy}>{busy ? 'Linking…' : `Link ${p.matched} and file Part B`}</button>
          </div>
        )}
      </div>
    </section>
  );
}

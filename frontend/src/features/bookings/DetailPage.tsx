import { useState } from 'react';
import { Link, useNavigate, useParams } from 'react-router-dom';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import { api, errMsg } from '../../lib/api';
import { Icon } from '../../lib/icons';
import { Bd, ErrorBox, Loading, Modal, fv, toast } from '../../lib/ui';
import { cap, fc, fdt, fe } from '../../lib/format';
import { useNow } from '../../lib/queries';
import { STAGES, type Detail, type StageKey } from '../../lib/types';
import { EwbBadge } from './common';
import { EwbTab } from './EwbTab';
import { LrTab } from './LrTab';
import { RailTab } from './RailTab';
import { LocTab } from './LocTab';
import { copyLink, QrDialog } from './LrTab';

const TABS: [string, string][] = [['ewb', 'e-Way Bill'], ['lr', 'LR'], ['rail', 'Rail'], ['loc', 'Location history']];

export const useDetail = (id: number) =>
  useQuery({ queryKey: ['booking', id], queryFn: () => api.get<Detail>(`/api/v1/bookings/${id}`) });

/** Runs an action, refreshes every view (tower, lists, nav count) and reports the outcome. */
export function useAct() {
  const qc = useQueryClient();
  const [busy, setBusy] = useState(false);
  const run = async (f: () => Promise<unknown>, ok: string) => {
    setBusy(true);
    try { await f(); toast(ok); } catch (e) { toast(errMsg(e)); } finally { await qc.invalidateQueries(); setBusy(false); }
  };
  return { busy, run };
}

export function DetailPage() {
  const { id: idS, tab: tabP } = useParams();
  const id = Number(idS);
  const tab = TABS.some(([k]) => k === tabP) ? tabP! : 'ewb';
  const nav = useNavigate();
  const now = useNow();
  const qc = useQueryClient();
  const q = useDetail(id);
  const { busy, run } = useAct();
  const [dlg, setDlg] = useState<'' | 'truck2' | 'pod' | 'qr'>('');
  if (q.isPending) return <Loading />;
  if (q.error) return <><ErrorBox e={q.error} /><p className="pad"><Link to="/bookings">Back to bookings</Link></p></>;
  const d = q.data;
  const b = d.booking;
  const open = b.stage !== 'delivered';
  const rk = d.rail?.rake;
  const lastEv = d.rail?.events.at(-1);
  const i = STAGES.indexOf(b.stage);
  const partbGap = d.exceptions.find((x) => x.type === 'PARTB');
  const lastFiled = [...d.ewb.partB].reverse().find((p) => p.status === 'FILED');

  const next: Partial<Record<StageKey, [string, () => void]>> = {
    road1: ['Record gate-in', () => run(() => api.post(`/api/v1/bookings/${id}/gate-in`), `Gate-in recorded at ${b.originTerminal}.`)],
    terminal: ['Enter RR / FNR', () => nav(`/bookings/${id}/rail`)],
    arrived: ['Add last-mile truck', () => setDlg('truck2')],
    road2: ['Mark delivered', () => setDlg('pod')],
  };
  const nx = next[b.stage];

  const steps: [StageKey, string, string, string][] = [
    ['road1', 'First mile', 'truck', b.fmVehicle], ['terminal', 'Origin terminal', 'box', b.originTerminal],
    ['rail', 'Rail', 'rail', rk ? `RR ${rk.rrNo}` : '—'], ['arrived', 'Dest. terminal', 'box', b.destTerminal],
    ['road2', 'Last mile', 'truck', b.lmVehicle ?? '—'], ['delivered', 'Delivered', 'check', b.deliveredAt ? fdt(b.deliveredAt) : '—'],
  ];
  const sub: Partial<Record<StageKey, string>> = {
    road1: `Left ${fdt(b.createdAt)}`, terminal: b.gateInAt ? `In since ${fdt(b.gateInAt)}` : '',
    rail: rk ? `At ${lastEv?.station ?? rk.fromStation}${rk.eta ? ` · ETA ${fdt(rk.eta)}` : ''}` : '',
    arrived: b.arrivedAt ? `In since ${fdt(b.arrivedAt)}` : '', road2: b.gateOutAt ? `Out ${fdt(b.gateOutAt)}` : '',
  };

  return (
    <>
      <div className="ph">
        <div>
          <Link to="/bookings" className="tiny"><Icon n="back" s={12} /> Bookings</Link>
          <h1 className="num">{fc(b.containerNo)}</h1>
          <p className="sub">{b.consignorCity} → {b.consigneeCity} · {b.goods} · {b.containerSize}ft <span className="tiny">· {b.bookingNo}</span></p>
        </div>
        <div className="acts">
          <a className="btn ghost" href={d.bookingUrl} target="_blank" rel="noopener"><Icon n="link" s={16} />Customer view</a>
          <button className="ghost" onClick={() => copyLink(d.bookingUrl, 'Booking link')} data-url={d.bookingUrl}>Copy booking link</button>
          <button className="ghost" onClick={() => setDlg('qr')}>Booking QR</button>
          {nx && <button onClick={nx[1]} disabled={busy}>{nx[0]}</button>}
        </div>
      </div>
      <div className="docs">
        <div><small>Invoice</small><b className="num">{b.invoiceNo}</b></div>
        <div><small>e-Way Bill</small><b className="num">{fe(b.ewbNo)}</b><EwbBadge expiresAt={d.ewb.ewb.expiresAt} open={open} now={now} /></div>
        <div><small>LR</small><b className="num"><Link to={`/bookings/${id}/lr`}>{d.lr.lrNo}</Link></b><span className="tiny">v{d.lr.currentVersion}</span></div>
        <div><small>RR / FNR</small><b className="num">{rk ? `${rk.rrNo} / ${rk.fnr}` : 'Not linked'}</b>{d.rail && <span className="tiny">EWB doc {d.rail.docNo}</span>}</div>
      </div>
      <section className="card stp" aria-label="Journey">
        {steps.map(([k, l, icn, v]) => {
          const j = STAGES.indexOf(k);
          return (
            <div key={k} className={`st ${i > j || b.stage === 'delivered' ? 'd' : i === j ? 'c' : ''}`}>
              <div className="k"><Icon n={icn} s={14} />{l}</div><div className="v">{v}</div>
              {i === j && sub[k] && <div className="t">{sub[k]}</div>}
            </div>
          );
        })}
      </section>
      {open && (partbGap ? (
        <div className="pbl r" role="alert"><Icon n="alert" /><span className="grow">{partbGap.detail}</span>
          <button className="red sm" disabled={busy} onClick={() => run(() => api.post(`/api/v1/bookings/${id}/ewb/partb`), 'Part B filed.')}>File Part B</button></div>
      ) : lastFiled ? (
        <div className="pbl g"><Icon n="check" /><span className="grow">EWB Part B matches the current leg: <b>{cap(lastFiled.mode)} · {lastFiled.ref}</b></span></div>
      ) : null)}
      <section className="card">
        <div className="tabs" role="tablist">
          {TABS.map(([k, t]) => (
            <button key={k} role="tab" aria-selected={tab === k} className={tab === k ? 'on' : ''} onClick={() => nav(`/bookings/${id}/${k}`, { replace: true })}>{t}</button>
          ))}
        </div>
        {tab === 'ewb' && <EwbTab d={d} />}
        {tab === 'lr' && <LrTab d={d} />}
        {tab === 'rail' && <RailTab d={d} />}
        {tab === 'loc' && <LocTab d={d} />}
      </section>
      {dlg === 'qr' && <QrDialog url={d.bookingUrl} title="Booking QR" note="Shows the whole journey, including rail. Share it with the consignor or consignee." onClose={() => setDlg('')} />}
      {dlg === 'truck2' && (
        <Modal title="Add last-mile truck" okLabel="Save and revise LR" onClose={() => setDlg('')}
          onOk={async (f) => {
            await api.post(`/api/v1/bookings/${id}/last-mile`, { vehicle: fv(f, 'tno'), driver: fv(f, 'drv'), driverMobile: fv(f, 'mob') });
            await qc.invalidateQueries();
            toast('Last-mile truck saved. LR revised and Part B filed.');
          }}>
          <p className="tiny">Saving issues a new LR revision and files EWB Part B with this truck.</p>
          <label>Vehicle number<input name="tno" placeholder="MH 04 AB 1234" style={{ textTransform: 'uppercase' }} /></label>
          <label>Driver name<input name="drv" /></label>
          <label>Driver mobile<input name="mob" inputMode="numeric" /></label>
        </Modal>
      )}
      {dlg === 'pod' && (
        <Modal title="Mark delivered" okLabel="Mark delivered" onClose={() => setDlg('')}
          onOk={async (f) => {
            await api.post(`/api/v1/bookings/${id}/pod`, { receivedBy: fv(f, 'rb'), note: fv(f, 'note') });
            await qc.invalidateQueries();
            toast('Delivered. The e-Way Bill is closed.');
          }}>
          <label>Received by<input name="rb" /></label>
          <label>Note (optional)<input name="note" /></label>
        </Modal>
      )}
    </>
  );
}

export const PartBStatus = ({ s }: { s: string }) =>
  s === 'FILED' ? <Bd c="g">Filed</Bd> : s === 'FAILED' ? <Bd c="r">Failed</Bd> : <Bd c="a">Retrying</Bd>;

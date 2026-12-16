import { useState, type FormEvent } from 'react';
import { Link, useNavigate } from 'react-router-dom';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import { api, ApiError, errMsg } from '../../lib/api';
import { Icon } from '../../lib/icons';
import { Bd, fv, toast } from '../../lib/ui';
import { fdt, inr, inrPaise } from '../../lib/format';
import type { Detail, EwbInfo, SettingsResp } from '../../lib/types';

type St = { st: 'idle' | 'loading' | 'ok' | 'blocked'; err?: string; info?: EwbInfo };

/** BKG-002..BKG-006. */
export function NewBookingPage() {
  const nav = useNavigate();
  const qc = useQueryClient();
  const [ewb, setEwb] = useState('');
  const [s, setS] = useState<St>({ st: 'idle' });
  const [fr, setFr] = useState({ fm: '', rail: '', lm: '' });
  const [cerr, setCerr] = useState('');
  const [saving, setSaving] = useState(false);
  const terminals = useQuery({ queryKey: ['terminals'], queryFn: () => api.get<string[]>('/api/v1/terminals'), staleTime: Infinity });
  const settings = useQuery({ queryKey: ['settings'], queryFn: () => api.get<SettingsResp>('/api/v1/settings') });
  const sandbox = settings.data && settings.data.settings.gspMode !== 'LIVE';

  const fetchEwb = async (e?: FormEvent, n = ewb) => {
    e?.preventDefault();
    setS({ st: 'loading' });
    try {
      const info = await api.post<EwbInfo>('/api/v1/ewb/fetch', { ewbNo: n });
      setS({ st: 'ok', info });
    } catch (x) {
      if (x instanceof ApiError && x.code === 'NOT_TRANSPORTER') setS({ st: 'blocked', err: x.message });
      else setS({ st: 'idle', err: errMsg(x) });
    }
  };

  const create = async (e: FormEvent<HTMLFormElement>) => {
    e.preventDefault();
    const f = e.currentTarget;
    const num = (v: string) => (v === '' ? null : Number(v.replace(/[,₹\s]/g, '')));
    setSaving(true); setCerr('');
    try {
      const d = await api.post<Detail>('/api/v1/bookings', {
        ewbNo: s.info!.ewbNo, containerNo: fv(f, 'cont').toUpperCase(), containerSize: fv(f, 'size'), sealNo: fv(f, 'seal'),
        grossWeightTonnes: num(fv(f, 'wt')), originTerminal: fv(f, 'o'), destTerminal: fv(f, 'd'), paymentMode: fv(f, 'pay'),
        freightFirstMile: num(fr.fm), freightRail: num(fr.rail), freightLastMile: num(fr.lm),
        vehicle: fv(f, 'tno'), driver: fv(f, 'drv'), driverMobile: fv(f, 'mob'),
      });
      await qc.invalidateQueries();
      toast(`Booking created. LR ${d.lr.lrNo} v${d.lr.currentVersion} issued.`);
      nav(`/bookings/${d.booking.id}/lr`);
    } catch (x) { setCerr(errMsg(x)); } finally { setSaving(false); }
  };

  const reset = () => { setS({ st: 'idle' }); setEwb(''); setFr({ fm: '', rail: '', lm: '' }); setCerr(''); };
  const d = s.info;
  const allIn = ['fm', 'rail', 'lm'].reduce((a, k) => a + (Number(fr[k as keyof typeof fr]) || 0), 0);
  const [head, ...rest] = (s.err ?? '').split('. ');

  return (
    <>
      <div className="ph">
        <div>
          <Link to="/bookings" className="tiny"><Icon n="back" s={12} /> Bookings</Link>
          <h1>New booking</h1>
          <p className="sub">Start with the e-Way Bill. FreightFlow fetches it and checks that you are the transporter.</p>
        </div>
      </div>
      <section className="card">
        <div className="ch"><h2>1 · e-Way Bill</h2>{s.st === 'ok' ? <Bd c="g">You are the transporter</Bd> : s.st === 'blocked' ? <Bd c="r">Blocked</Bd> : null}</div>
        <form onSubmit={fetchEwb} className="pad" style={{ display: 'grid', gap: 12 }}>
          <div className="fl" style={{ alignItems: 'flex-end' }}>
            <label style={{ flex: '1 1 260px' }}>EWB number (12 digits)
              <input name="ewb" inputMode="numeric" value={ewb} onChange={(e) => setEwb(e.target.value)} placeholder="e.g. 6122 2503 1188" disabled={s.st === 'ok'} />
            </label>
            <button type="submit" disabled={s.st === 'loading' || s.st === 'ok' || !ewb.trim()}>{s.st === 'loading' ? 'Fetching from GSP…' : 'Fetch e-Way Bill'}</button>
          </div>
          {sandbox && s.st !== 'ok' && (
            <div className="fl tiny" style={{ alignItems: 'center' }}>Sandbox numbers:
              <button type="button" className="pill" onClick={() => { setEwb('612225031188'); fetchEwb(undefined, '612225031188'); }}>6122 2503 1188 · you are transporter</button>
              <button type="button" className="pill" onClick={() => { setEwb('612225034410'); fetchEwb(undefined, '612225034410'); }}>6122 2503 4410 · other transporter</button>
            </div>
          )}
          {s.st === 'idle' && s.err && <p className="err" role="alert">{s.err}</p>}
        </form>
        {s.st === 'blocked' && (
          <div style={{ padding: '0 18px 18px' }}>
            <div className="note r" role="alert"><Icon n="alert" /><div><b>{head}.</b><br />{rest.join('. ')}</div></div>
          </div>
        )}
        {d && (
          <div style={{ padding: '0 18px 18px' }}>
            <div className="kv">
              {([
                ['Consignor', `${d.consignor.name} · ${d.consignor.city}`], ['Consignee', `${d.consignee.name} · ${d.consignee.city}`],
                ['Invoice', `${d.invoiceNo} · ${inrPaise(d.invoiceValuePaise)}`], ['Goods', `${d.goods} · HSN ${d.hsn}`],
                ['Distance', `${d.distanceKm} km`], ['Generated', fdt(d.generatedAt)], ['Valid until', fdt(d.validUntil)],
                ['Transporter', d.transporterName],
              ] as const).map(([k, v]) => <div key={k}><small>{k}</small><b>{v}</b></div>)}
            </div>
          </div>
        )}
      </section>
      {s.st === 'ok' && (
        <form onSubmit={create} className="card" noValidate>
          <div className="ch"><h2>2 · Container, route and first-mile truck</h2><span className="tiny">Booking No. is assigned on save</span></div>
          <div className="pad" style={{ display: 'grid', gap: 18 }}>
            <div className="fg">
              <label>Container number<input name="cont" placeholder="ABCU1234567" style={{ textTransform: 'uppercase' }} /></label>
              <label>Size<select name="size" defaultValue="40"><option>40</option><option>20</option></select></label>
              <label>Seal number<input name="seal" placeholder="Seal" /></label>
              <label>Gross weight (t)<input name="wt" inputMode="decimal" /></label>
            </div>
            <div className="fg">
              <label>Origin terminal<select name="o" defaultValue=""><option value="" disabled>Choose terminal</option>{terminals.data?.map((t) => <option key={t}>{t}</option>)}</select></label>
              <label>Destination terminal<select name="d" defaultValue=""><option value="" disabled>Choose terminal</option>{terminals.data?.map((t) => <option key={t}>{t}</option>)}</select></label>
              <label>Payment mode<select name="pay" defaultValue="PAID"><option>PAID</option><option>TO PAY</option><option>BILLING</option></select></label>
            </div>
            <div>
              <h3 style={{ marginBottom: 8 }}>Freight (the LR shows the road legs; rail is kept for billing)</h3>
              <div className="fg">
                <label>First mile ₹<input name="cfm" inputMode="numeric" value={fr.fm} onChange={(e) => setFr({ ...fr, fm: e.target.value })} /></label>
                <label>Rail ₹<input name="crail" inputMode="numeric" value={fr.rail} onChange={(e) => setFr({ ...fr, rail: e.target.value })} /></label>
                <label>Last mile ₹<input name="clm" inputMode="numeric" value={fr.lm} onChange={(e) => setFr({ ...fr, lm: e.target.value })} /></label>
                <label>All-in door to door<input disabled value={inr(allIn)} /></label>
              </div>
            </div>
            <div>
              <h3 style={{ marginBottom: 8 }}>First-mile truck</h3>
              <div className="fg">
                <label>Vehicle number<input name="tno" placeholder="MH 04 AB 1234" style={{ textTransform: 'uppercase' }} /></label>
                <label>Driver name<input name="drv" /></label>
                <label>Driver mobile<input name="mob" inputMode="numeric" /></label>
              </div>
            </div>
            <div className="note o"><Icon n="check" /><div>On save, FreightFlow issues <b>LR v1.0</b> with a QR code and files <b>EWB Part B</b> with this truck through the GSP, before the truck leaves the consignor.</div></div>
            {cerr && <p className="err" role="alert">{cerr}</p>}
            <div className="acts">
              <button type="submit" disabled={saving}>{saving ? 'Creating…' : 'Create booking and issue LR'}</button>
              <button type="button" className="sec" onClick={reset}>Start over</button>
            </div>
          </div>
        </form>
      )}
    </>
  );
}

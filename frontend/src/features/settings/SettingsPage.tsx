import { useState, type FormEvent } from 'react';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import { api, errMsg } from '../../lib/api';
import { Bd, ErrorBox, Loading, Modal, fv, toast } from '../../lib/ui';
import { useNow } from '../../lib/queries';
import type { SettingsResp } from '../../lib/types';

/** SET-001..SET-008. */
export function SettingsPage() {
  const qc = useQueryClient();
  const now = useNow();
  const q = useQuery({ queryKey: ['settings'], queryFn: () => api.get<SettingsResp>('/api/v1/settings') });
  const [err, setErr] = useState('');
  const [busy, setBusy] = useState(false);
  const [creds, setCreds] = useState(false);
  if (q.isPending) return <Loading />;
  if (q.error) return <ErrorBox e={q.error} />;
  const { tenant: t, settings: s } = q.data;
  const istDay = new Date(now + 5.5 * 36e5);
  const ddmmyy = [istDay.getUTCDate(), istDay.getUTCMonth() + 1, istDay.getUTCFullYear() % 100].map((n) => String(n).padStart(2, '0')).join('');
  const fyStart = istDay.getUTCMonth() >= 3 ? istDay.getUTCFullYear() : istDay.getUTCFullYear() - 1;
  const fy = `${String(fyStart % 100).padStart(2, '0')}-${String((fyStart + 1) % 100).padStart(2, '0')}`;

  const save = async (e: FormEvent<HTMLFormElement>) => {
    e.preventDefault();
    const f = e.currentTarget;
    const on = (n: string) => (f.elements.namedItem(n) as HTMLInputElement).checked;
    setBusy(true); setErr('');
    try {
      await api.put('/api/v1/settings', {
        lrTerms: fv(f, 'terms'), freeTimeHours: Number(fv(f, 'free')), groundRentPerDayRupees: Number(fv(f, 'ground').replace(/[,₹\s]/g, '')),
        digestTime: fv(f, 'digest'), alertEmails: fv(f, 'alerts'), loginPasswordEnabled: on('pw'), loginOtpEnabled: on('otp'),
        autoExtendDefault: on('auto'),
      });
      await qc.invalidateQueries();
      toast('Settings saved.');
    } catch (x) { setErr(errMsg(x)); } finally { setBusy(false); }
  };
  const sw = { display: 'flex', alignItems: 'center', justifyContent: 'space-between' };
  return (
    <>
      <div className="ph"><div><h1>Settings</h1><p className="sub">Tenant settings for {t.name}. Platform branding stays FreightFlow; documents carry your identity.</p></div></div>
      <form onSubmit={save} className="g2" key={JSON.stringify(s)}>
        <section className="card"><div className="ch"><h2>Numbering and documents</h2></div>
          <div className="pad" style={{ display: 'grid', gap: 12 }}>
            <label>Booking No. format (internal)<input value="BKG-DDMMYY-NNNN" disabled /></label>
            <p className="tiny">Example: BKG-{ddmmyy}-0001 · resets each day</p>
            <label>LR number format<input value={`${t.lrPrefix}/<FY>/${t.serviceLine}/NNNNNN`} disabled /></label>
            <p className="tiny">Example: {t.lrPrefix}/{fy}/{t.serviceLine}/000412 · resets each April, gap-free</p>
            <label>LR terms and conditions<textarea name="terms" maxLength={2000} defaultValue={s.lrTerms} /></label>
            <p className="tiny">New terms print on new LR versions only.</p>
          </div>
        </section>
        <section className="card"><div className="ch"><h2>Operations</h2></div>
          <div className="pad" style={{ display: 'grid', gap: 12 }}>
            <div className="fg">
              <label>Terminal free time (hours)<input name="free" inputMode="numeric" defaultValue={s.freeTimeHours} /></label>
              <label>Ground rent per day (₹)<input name="ground" inputMode="numeric" defaultValue={s.groundRentPerDayPaise / 100} /></label>
            </div>
            <div className="fg">
              <label>Customer daily digest at<input name="digest" defaultValue={s.digestTime} /></label>
              <label>Alert recipients<input name="alerts" defaultValue={s.alertEmails} placeholder="ops@example.com, …" /></label>
            </div>
            <label style={sw}>Auto-extend new bookings<input type="checkbox" className="sw" name="auto" defaultChecked={s.autoExtendDefault} /></label>
          </div>
        </section>
        <section className="card"><div className="ch"><h2>Sign-in</h2></div>
          <div className="pad" style={{ display: 'grid', gap: 12 }}>
            <label style={sw}>Username and password<input type="checkbox" className="sw" name="pw" defaultChecked={s.loginPasswordEnabled} /></label>
            <label style={sw}>Mobile number and OTP (SMS)<input type="checkbox" className="sw" name="otp" defaultChecked={s.loginOtpEnabled} /></label>
            <p className="tiny">At least one method must stay on.</p>
          </div>
        </section>
        <section className="card"><div className="ch"><h2>e-Way Bill filing (GSP)</h2><Bd c={s.gspMode === 'LIVE' ? 'g' : 'a'}>{s.gspMode === 'LIVE' ? 'Live' : 'Sandbox'}</Bd></div>
          <div className="pad" style={{ display: 'grid', gap: 12 }}>
            <div className="kv">
              <div><small>Provider</small><b>{s.gspProvider}</b></div>
              <div><small>Transporter GSTIN</small><b>{t.gstin}</b></div>
              <div><small>Credentials</small><b>{s.gspCredentialsSupplied ? 'Supplied (stored encrypted)' : 'Not supplied yet'}</b></div>
            </div>
            <div><button type="button" className="sec sm" onClick={() => setCreds(true)}>{s.gspCredentialsSupplied ? 'Replace credentials' : 'Enter credentials'}</button></div>
            <p className="tiny">FreightFlow files every Part B update and extension through the GSP. Staff never use the NIC portal directly.</p>
          </div>
        </section>
        {err && <p className="err" role="alert">{err}</p>}
        <div className="acts"><button type="submit" disabled={busy}>{busy ? 'Saving…' : 'Save settings'}</button></div>
      </form>
      {creds && (
        <Modal title="GSP credentials" okLabel="Save credentials" onClose={() => setCreds(false)}
          onOk={async (f) => {
            await api.put('/api/v1/settings/gsp-credentials', { username: fv(f, 'u'), password: fv(f, 'p') });
            await qc.invalidateQueries({ queryKey: ['settings'] });
            toast('GSP credentials saved.');
          }}>
          <p className="tiny">Credentials are stored encrypted and are never shown again.</p>
          <label>GSP username<input name="u" autoComplete="off" /></label>
          <label>GSP password<input name="p" type="password" autoComplete="new-password" /></label>
        </Modal>
      )}
    </>
  );
}

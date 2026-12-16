import { useEffect, useState, type FormEvent } from 'react';
import { useNavigate } from 'react-router-dom';
import { useQueryClient } from '@tanstack/react-query';
import { api, errMsg } from '../../lib/api';
import { Icon } from '../../lib/icons';
import { Modal, fv, toast } from '../../lib/ui';

type Mode = 'pw' | 'otp';

/** AUTH-001, AUTH-002, AUTH-009, AUTH-010. */
export function LoginPage() {
  const nav = useNavigate();
  const qc = useQueryClient();
  const [mode, setMode] = useState<Mode>('pw');
  const [mobile, setMobile] = useState('');
  const [otpSent, setOtpSent] = useState(false);
  const [wait, setWait] = useState(0);
  const [err, setErr] = useState('');
  const [busy, setBusy] = useState(false);
  const [forgot, setForgot] = useState(false);

  useEffect(() => {
    if (wait <= 0) return;
    const t = setTimeout(() => setWait(wait - 1), 1000);
    return () => clearTimeout(t);
  }, [wait]);

  const done = async () => {
    qc.clear();
    nav('/tower', { replace: true });
  };

  const run = async (f: () => Promise<unknown>) => {
    setBusy(true); setErr('');
    try { await f(); } catch (e) { setErr(errMsg(e)); } finally { setBusy(false); }
  };

  const submit = (e: FormEvent<HTMLFormElement>) => {
    e.preventDefault();
    const f = e.currentTarget;
    if (mode === 'pw') {
      run(async () => { await api.post('/api/v1/auth/login', { username: fv(f, 'u'), password: fv(f, 'p') }); await done(); });
    } else {
      run(async () => { await api.post('/api/v1/auth/otp/verify', { mobile, code: fv(f, 'o') }); await done(); });
    }
  };

  const sendOtp = () => run(async () => {
    await api.post('/api/v1/auth/otp/send', { mobile });
    setOtpSent(true); setWait(30);
    toast('OTP sent by SMS.');
  });

  const switchMode = (m: Mode) => { setMode(m); setErr(''); };

  return (
    <div className="login">
      <section className="lp">
        <div className="ffw"><i><Icon n="flag" s={16} /></i>FreightFlow</div>
        <div style={{ display: 'grid', gap: 16 }}>
          <h1>Every container, every leg, one record.</h1>
          <p>Road, rail and road again. e-Way Bills, LRs and railway receipts stay in step, and validity is extended before it lapses.</p>
        </div>
        <Illustration />
        <p className="tiny" style={{ color: '#B7BB9E' }}>FreightFlow for road–rail–road container operators</p>
      </section>
      <section className="lf">
        <div className="lc">
          <div><p className="tiny">FreightFlow</p><h1 style={{ fontSize: 28 }}>Sign in</h1><p className="sub">Operator workspace</p></div>
          <div className="seg" role="tablist">
            <button role="tab" aria-selected={mode === 'pw'} className={mode === 'pw' ? 'on' : ''} onClick={() => switchMode('pw')}>Username &amp; password</button>
            <button role="tab" aria-selected={mode === 'otp'} className={mode === 'otp' ? 'on' : ''} onClick={() => switchMode('otp')}>Mobile &amp; OTP</button>
          </div>
          <form onSubmit={submit} className="card pad" style={{ display: 'grid', gap: 14 }}>
            {mode === 'pw' ? (
              <>
                <label>Username<input name="u" autoComplete="username" required /></label>
                <label>Password<input name="p" type="password" autoComplete="current-password" required /></label>
                <a href="#" onClick={(e) => { e.preventDefault(); setForgot(true); }} className="tiny" style={{ color: 'var(--accInk)' }}>Forgot password?</a>
              </>
            ) : (
              <>
                <label>Mobile number<input name="m" inputMode="numeric" autoComplete="tel" value={mobile} onChange={(e) => setMobile(e.target.value)} /></label>
                {otpSent ? (
                  <>
                    <label>OTP sent by SMS<input name="o" inputMode="numeric" autoComplete="one-time-code" placeholder="6-digit OTP" required /></label>
                    <p className="tiny">
                      {wait > 0 ? `Resend in 0:${String(wait).padStart(2, '0')}` : <a href="#" onClick={(e) => { e.preventDefault(); sendOtp(); }}>Resend OTP</a>}
                    </p>
                  </>
                ) : (
                  <button type="button" className="sec" onClick={sendOtp} disabled={busy || !mobile.trim()}>Send OTP</button>
                )}
              </>
            )}
            {err && <p className="err" role="alert">{err}</p>}
            <button type="submit" disabled={busy || (mode === 'otp' && !otpSent)}>{busy ? 'Signing in…' : 'Sign in'}</button>
          </form>
          <p className="tiny">Both sign-in methods can be switched off in Settings.</p>
        </div>
      </section>
      {forgot && <ForgotPassword onClose={() => setForgot(false)} />}
    </div>
  );
}

/** AUTH-009: reset by OTP to the registered mobile. */
function ForgotPassword({ onClose }: { onClose: () => void }) {
  const [mobile, setMobile] = useState('');
  const [sent, setSent] = useState(false);
  return (
    <Modal title="Reset password" okLabel={sent ? 'Set new password' : 'Send OTP'} onClose={onClose}
      onOk={async (f) => {
        if (!sent) {
          await api.post('/api/v1/auth/otp/send', { mobile });
          setSent(true);
          toast('OTP sent. Enter it with your new password.');
          return false;
        }
        await api.post('/api/v1/auth/password/reset', { mobile, code: fv(f, 'code'), newPassword: fv(f, 'np') });
        toast('Password changed. Sign in with the new password.');
      }}>
      <label>Registered mobile number<input name="mobile" inputMode="numeric" value={mobile} onChange={(e) => setMobile(e.target.value)} /></label>
      {sent && (
        <>
          <label>OTP<input name="code" inputMode="numeric" autoComplete="one-time-code" /></label>
          <label>New password (at least 8 characters)<input name="np" type="password" autoComplete="new-password" /></label>
        </>
      )}
    </Modal>
  );
}

function Illustration() {
  const t = { fontSize: 11, textAnchor: 'middle' as const, fill: '#3B4620', fontFamily: 'Inter', fontWeight: 700 };
  return (
    <svg className="ill" viewBox="0 0 620 180" role="img" aria-label="A container moving from truck to train to truck">
      <line x1="10" y1="150" x2="610" y2="150" stroke="#8C9663" strokeWidth="2" />
      <g stroke="#C9D2A4" strokeWidth="2" fill="none"><path d="M200 162h220" /><path d="M200 168h220" /></g>
      <g><rect x="30" y="92" width="90" height="40" rx="3" fill="#C9D2A4" /><rect x="122" y="104" width="34" height="28" rx="4" fill="#EDEBDD" /><circle cx="52" cy="140" r="9" fill="#22241C" /><circle cx="138" cy="140" r="9" fill="#22241C" /><text x="75" y="117" {...t}>TRUCK 1</text></g>
      <g><rect x="215" y="98" width="86" height="40" rx="3" fill="#EDEBDD" /><rect x="305" y="98" width="86" height="40" rx="3" fill="#C9D2A4" /><rect x="200" y="138" width="205" height="8" fill="#8C9663" /><text x="258" y="122" {...t}>RR · FNR</text><text x="348" y="122" {...t}>RAKE</text></g>
      <g><rect x="470" y="92" width="90" height="40" rx="3" fill="#C9D2A4" /><rect x="562" y="104" width="34" height="28" rx="4" fill="#EDEBDD" /><circle cx="492" cy="140" r="9" fill="#22241C" /><circle cx="578" cy="140" r="9" fill="#22241C" /><text x="515" y="117" {...t}>TRUCK 2</text></g>
      <g fill="#EDEBDD" fontFamily="Inter" fontSize="12"><text x="75" y="60" textAnchor="middle">First mile</text><text x="303" y="60" textAnchor="middle">Rail leg</text><text x="533" y="60" textAnchor="middle">Last mile</text></g>
      <g stroke="#EDEBDD" strokeDasharray="3 4"><line x1="165" y1="56" x2="240" y2="56" /><line x1="368" y1="56" x2="455" y2="56" /></g>
    </svg>
  );
}

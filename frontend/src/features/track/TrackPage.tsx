import { useParams } from 'react-router-dom';
import { useQuery } from '@tanstack/react-query';
import { api, ApiError } from '../../lib/api';
import { Loading } from '../../lib/ui';
import { fc, initials } from '../../lib/format';
import type { LrPublicView, PublicView } from '../../lib/types';

/** TRK-001..TRK-006, TRK-009: booking link, the whole journey. Public, no prices / GSTIN / personal details. */
export function TrackPage() {
  const { token } = useParams();
  const q = useQuery({ queryKey: ['track', token], queryFn: () => api.get<PublicView>(`/api/v1/public/track/${token}`), retry: false });
  if (q.isPending) return <div className="trk"><Loading /></div>;
  if (q.error) {
    const nf = q.error instanceof ApiError && q.error.status === 404;
    return <div className="trk"><p className="pad">{nf ? 'Tracking link not found.' : q.error.message}</p></div>;
  }
  const v = q.data;
  const short = v.tenantName.split(' ').slice(0, 2).join(' ');
  return (
    <div className="trk">
      <header className="fl" style={{ alignItems: 'center', gap: 10 }}>
        <div className="mark">{initials(short)}</div>
        <div><b className="strong">{short}</b><div className="tiny">Container tracking</div></div>
      </header>
      <section className="card pad" style={{ display: 'grid', gap: 14 }}>
        <div>
          <span className="tiny">LR {v.lrNo}</span>
          <h1 style={{ fontSize: 26 }}>{v.headline}</h1>
          {v.lastSeen && <p className="sub">{v.lastSeen}</p>}
        </div>
        <div className="steps">{v.steps.map((s) => <div key={s.name} className={s.state === 'done' ? 'd' : s.state === 'current' ? 'c' : ''}><i />{s.name}</div>)}</div>
        <div className="kv">
          <div><small>Container</small><b className="num">{fc(v.containerNo)}</b></div>
          <div><small>From → to</small><b>{v.fromCity} → {v.toCity}</b></div>
          <div><small>{v.deliveryLabel}</small><b className="num">{v.deliveryDate}</b></div>
          <div><small>e-Way Bill valid until</small><b className="num">{v.ewbValidUntil}</b></div>
        </div>
      </section>
      <section className="card">
        <div className="ch"><h2>Updates</h2><span className="tiny">IST</span></div>
        <div className="tl">
          {v.updates.map((u, j) => (
            <div className="ti" key={j}><span className="tiny num">{u.time}</span><span className={`dot ${j ? 'f' : ''}`} /><span>{u.text}<div className="tiny">{u.place}</div></span></div>
          ))}
        </div>
      </section>
      <p className="tiny" style={{ textAlign: 'center' }}>No prices, GSTINs or personal details are shown on this page.<br />Powered by FreightFlow</p>
    </div>
  );
}

/** TRK-010: the LR link (QR on the LR) shows the road legs of this LR only: no rail, trucks or drivers. */
export function LrTrackPage() {
  const { token } = useParams();
  const q = useQuery({ queryKey: ['track-lr', token], queryFn: () => api.get<LrPublicView>(`/api/v1/public/track/lr/${token}`), retry: false });
  if (q.isPending) return <div className="trk"><Loading /></div>;
  if (q.error) {
    const nf = q.error instanceof ApiError && q.error.status === 404;
    return <div className="trk"><p className="pad">{nf ? 'LR link not found.' : q.error.message}</p></div>;
  }
  const v = q.data;
  const short = v.tenantName.split(' ').slice(0, 2).join(' ');
  return (
    <div className="trk">
      <header className="fl" style={{ alignItems: 'center', gap: 10 }}>
        <div className="mark">{initials(short)}</div>
        <div><b className="strong">{short}</b><div className="tiny">Lorry receipt</div></div>
      </header>
      <section className="card pad" style={{ display: 'grid', gap: 14 }}>
        <div><span className="tiny">Lorry receipt</span><h1 style={{ fontSize: 26 }} className="num">{v.lrNo}</h1><p className="sub">Version {v.version}</p></div>
        <div className="kv">
          <div><small>Container</small><b className="num">{fc(v.containerNo)}</b></div>
          <div><small>From → to</small><b>{v.fromCity} → {v.toCity}</b></div>
          <div><small>e-Way Bill valid until</small><b className="num">{v.ewbValidUntil}</b></div>
        </div>
      </section>
      <section className="card">
        <div className="ch"><h2>Road legs</h2><span className="tiny">IST</span></div>
        <table>
          <tbody>
            {v.legs.map((l) => (
              <tr key={l.name}><td className="strong">{l.name}</td><td>{l.from} → {l.to}</td><td data-leg={l.name}>{l.status}{l.time && <div className="tiny num">{l.time}</div>}</td></tr>
            ))}
          </tbody>
        </table>
      </section>
      {v.updates.length > 0 && (
        <section className="card">
          <div className="ch"><h2>Updates</h2></div>
          <div className="tl">
            {v.updates.map((u, j) => (
              <div className="ti" key={j}><span className="tiny num">{u.time}</span><span className={`dot ${j ? 'f' : ''}`} /><span>{u.text}<div className="tiny">{u.place}</div></span></div>
            ))}
          </div>
        </section>
      )}
      <p className="tiny" style={{ textAlign: 'center' }}>No prices, GSTINs or personal details are shown on this page.<br />Powered by FreightFlow</p>
    </div>
  );
}

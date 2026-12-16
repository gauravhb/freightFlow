import { Link, useNavigate, useSearchParams } from 'react-router-dom';
import { useQuery } from '@tanstack/react-query';
import { api } from '../../lib/api';
import { Icon } from '../../lib/icons';
import { ErrorBox, Loading } from '../../lib/ui';
import { fc, fe } from '../../lib/format';
import { useNow } from '../../lib/queries';
import type { Row } from '../../lib/types';
import { EwbBadge, Legs, stageText } from './common';

const FILTERS: [string, string][] = [
  ['all', 'All'], ['open', 'In transit'], ['road1', 'First mile'], ['terminal', 'Origin terminal'], ['rail', 'On rail'],
  ['arrived', 'Destination terminal'], ['road2', 'Last mile'], ['delivered', 'Delivered'],
];

/** BKG-011, BKG-012: one row per container; LR and RR are shortcuts to their tabs. */
export function BookingsPage() {
  const [p, setP] = useSearchParams();
  const nav = useNavigate();
  const now = useNow();
  const q = p.get('q') ?? '';
  const stage = p.get('stage') ?? 'all';
  const list = useQuery({
    queryKey: ['bookings', q],
    queryFn: () => api.get<Row[]>(`/api/v1/bookings${q ? `?q=${encodeURIComponent(q)}` : ''}`),
  });
  const setStage = (s: string) => { const n = new URLSearchParams(p); if (s === 'all') n.delete('stage'); else n.set('stage', s); setP(n); };
  const match = (r: Row, s: string) => s === 'all' || (s === 'open' ? r.open : r.stage === s);
  const rows = (list.data ?? []).filter((r) => match(r, stage));
  return (
    <>
      <div className="ph">
        <div>
          <h1>Bookings</h1>
          <p className="sub">One booking per container: invoice, EWB, LR (road) and RR (rail)
            {q && <> · search “{q}” <Link to="/bookings">clear</Link></>}</p>
        </div>
        <div className="acts"><Link className="btn" to="/new"><Icon n="plus" s={16} />New booking</Link></div>
      </div>
      <div className="fl">
        {FILTERS.filter(([k]) => k !== 'open' || stage === 'open').map(([k, t]) => (
          <button key={k} className={`pill ${stage === k ? 'on' : ''}`} onClick={() => setStage(k)}>
            {t} <span className="num">{(list.data ?? []).filter((r) => match(r, k)).length}</span>
          </button>
        ))}
      </div>
      <section className="card scroll">
        {list.isPending ? <Loading /> : list.error ? <ErrorBox e={list.error} /> : (
          <table>
            <thead><tr><th>Container</th><th>Route</th><th>Stage</th><th>e-Way Bill</th><th>LR (road)</th><th>RR / FNR (rail)</th></tr></thead>
            <tbody>
              {rows.map((b) => (
                <tr key={b.id} className="click" onClick={() => nav(`/bookings/${b.id}`)}>
                  <td><span className="strong num">{fc(b.containerNo)}</span><div className="tiny num">{b.containerSize}ft · {b.bookingNo}</div></td>
                  <td>{b.originTerminal} → {b.destTerminal}<div className="tiny">{b.consignor}</div></td>
                  <td><Legs stage={b.stage} /><div className="tiny">{stageText(b.stage, b)}</div></td>
                  <td><div className="num">{fe(b.ewbNo)}</div><EwbBadge expiresAt={b.ewbExpiresAt} open={b.open} now={now} /></td>
                  <td className="num">
                    <Link to={`/bookings/${b.id}/lr`} className="lk" title="Open LR" onClick={(e) => e.stopPropagation()}>{b.lrNo}</Link>
                    <div className="tiny">v{b.lrVersion}</div>
                  </td>
                  <td>
                    {b.rrNo
                      ? <><Link to={`/bookings/${b.id}/rail`} className="lk num" title="Open rail details" onClick={(e) => e.stopPropagation()}>RR {b.rrNo}</Link><div className="tiny num">FNR {b.fnr}</div></>
                      : <span className="tiny">Not linked yet</span>}
                  </td>
                </tr>
              ))}
              {!rows.length && <tr><td colSpan={6} className="tiny">No bookings match.</td></tr>}
            </tbody>
          </table>
        )}
      </section>
    </>
  );
}

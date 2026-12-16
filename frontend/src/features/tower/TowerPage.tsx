import { Link } from 'react-router-dom';
import { useQuery } from '@tanstack/react-query';
import { api } from '../../lib/api';
import { Icon } from '../../lib/icons';
import { ErrorBox, Loading } from '../../lib/ui';
import { fc, fd, fdt, wd } from '../../lib/format';
import type { Summary } from '../../lib/types';
import { ExcRow } from '../exceptions/ExceptionsPage';
import { ExtStatus } from '../bookings/common';

export const STAGE_COLOURS: Record<string, string> = { road1: '#CED6AC', terminal: '#9DAA6C', rail: '#55632F', arrived: '#7A8849', road2: '#B4BF8B' };

/** TWR-001..TWR-006. */
export function TowerPage() {
  const q = useQuery({ queryKey: ['tower'], queryFn: () => api.get<Summary>('/api/v1/control-tower/summary'), refetchInterval: 60_000 });
  if (q.isPending) return <Loading />;
  if (q.error) return <ErrorBox e={q.error} />;
  const s = q.data;
  const stages = Object.keys(s.byStage);
  return (
    <>
      <div className="ph">
        <div><h1>Control tower</h1><p className="sub">{wd(s.now)} {fd(s.now)}</p></div>
        <Link className="btn" to="/new"><Icon n="plus" s={16} />New booking</Link>
      </div>
      <div className="kpis">
        <Link to="/bookings?stage=open" className="card kpi"><b>{s.inTransit}</b><span>In transit</span></Link>
        <Link to="/extend" className="card kpi"><b>{s.expiring24h}</b><span>EWB expiring in 24h</span></Link>
        <Link to="/extend" className="card kpi"><b>{s.windowsOpen}</b><span>Extension windows open</span></Link>
        <Link to="/exceptions" className={`card kpi ${s.needAttention ? 'al' : ''}`}><b>{s.needAttention}</b><span>Need attention</span></Link>
      </div>
      <section className="card pad" style={{ display: 'grid', gap: 14 }}>
        <h2>Containers by stage</h2>
        <div className="sbar">
          {stages.map((k) => s.byStage[k] ? <i key={k} style={{ flex: s.byStage[k], background: STAGE_COLOURS[k] }} title={`${s.stageLabels[k]}: ${s.byStage[k]}`} /> : null)}
        </div>
        <div className="sleg">
          {stages.map((k) => (
            <Link key={k} to={`/bookings?stage=${k}`}><i style={{ background: STAGE_COLOURS[k] }} />{s.stageLabels[k]}<b>{s.byStage[k]}</b></Link>
          ))}
        </div>
      </section>
      <div className="g2">
        <section className="card">
          <div className="ch"><h2>Needs attention</h2><Link to="/exceptions" className="tiny strong">View all</Link></div>
          <div className="list">
            {s.topExceptions.length ? s.topExceptions.map((x) => <ExcRow key={x.key} x={x} compact />) : <p className="pad tiny">All clear.</p>}
          </div>
        </section>
        <section className="card">
          <div className="ch"><h2>e-Way Bills expiring soon</h2><Link to="/extend" className="tiny strong">Auto-extend</Link></div>
          <div className="list">
            {s.expiringSoon.length ? s.expiringSoon.map((u) => (
              <div className="row" key={u.bookingId}>
                <Link to={`/bookings/${u.bookingId}`} className="strong num">{fc(u.containerNo)}</Link>
                <Link to="/extend" className="tiny num grow">{fdt(u.expiresAt)}</Link>
                <ExtStatus u={u} />
              </div>
            )) : <p className="pad tiny">Nothing expires in the next 36 hours.</p>}
          </div>
        </section>
      </div>
    </>
  );
}

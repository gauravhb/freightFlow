import { api } from '../../lib/api';
import { Icon } from '../../lib/icons';
import { Bd } from '../../lib/ui';
import { cap, fdt } from '../../lib/format';
import { useNow } from '../../lib/queries';
import type { Detail } from '../../lib/types';
import { EwbBadge, ExtStatus, windowText } from './common';
import { PartBStatus, useAct } from './DetailPage';

/** EWB-004..EWB-008, EXT-007, EXT-008. */
export function EwbTab({ d }: { d: Detail }) {
  const now = useNow();
  const { busy, run } = useAct();
  const e = d.ewb.ewb, b = d.booking, open = b.stage !== 'delivered';
  const fail = d.exceptions.find((x) => x.type === 'EXPIRING' && x.tone === 'r');
  const alert = d.exceptions.find((x) => x.type === 'RR_ALERT');
  const id = b.id;
  return (
    <div className="pad" style={{ display: 'grid', gap: 18 }}>
      <div className="g4">
        <div className="stat"><small>Valid until</small><b className="num">{fdt(e.expiresAt)}</b><EwbBadge expiresAt={e.expiresAt} open={open} now={now} /></div>
        <div className="stat"><small>Extension window</small><b className="num" style={{ fontSize: 15 }}>{windowText(e.expiresAt)}</b>{open && <ExtStatus u={d.ewb.status} />}</div>
        <div className="stat"><small>Distance on EWB</small><b className="num">{e.distanceKm} km</b></div>
        <div className="stat"><small>Extensions</small><b className="num">{d.ewb.extensions.length}</b></div>
      </div>
      {open && fail && (
        <div className="pbl r" role="alert"><Icon n="alert" /><span className="grow">{fail.detail}</span>
          <button className="red sm" disabled={busy} onClick={() => run(() => api.post(`/api/v1/bookings/${id}/ewb/extend`), 'Extension filed.')}>Retry extension</button></div>
      )}
      {open && alert && (
        <div className="pbl r" role="alert"><Icon n="alert" /><span className="grow">RR portal alert. {alert.detail}</span>
          <a className="btn red sm" href={`/bookings/${id}/rail`}>Correct RR</a></div>
      )}
      {open && (
        <label className="fl" style={{ display: 'flex', alignItems: 'center', gap: 10 }}>
          <input type="checkbox" className="sw" checked={e.autoExtend} disabled={busy}
            onChange={(x) => run(() => api.patch(`/api/v1/bookings/${id}/ewb`, { autoExtend: x.target.checked }),
              x.target.checked ? 'Auto-extend switched on.' : 'Auto-extend switched off for this e-Way Bill.')} />
          <span>Extend this e-Way Bill automatically</span>
          {open && d.ewb.status?.windowOpen && <button className="sec sm" disabled={busy} onClick={() => run(() => api.post(`/api/v1/bookings/${id}/ewb/extend`), 'Extension filed.')}>Extend now</button>}
        </label>
      )}
      <div>
        <h3 className="mb8">Part B history</h3>
        <div className="card scroll">
          <table>
            <thead><tr><th>Filed</th><th>Mode</th><th>Vehicle / RR</th><th>Document no. sent</th><th>From place</th><th>Status</th></tr></thead>
            <tbody>
              {d.ewb.partB.map((p) => (
                <tr key={p.id}>
                  <td className="num">{fdt(p.filedAt ?? p.createdAt)}</td>
                  <td><Bd c={p.mode === 'RAIL' ? 'o' : 'n'}>{cap(p.mode)}</Bd></td>
                  <td className="num strong">{p.ref}</td>
                  <td className="num">{p.docNo ?? p.ref}{p.portalAlertCode && <div><Bd c="r">Portal {p.portalAlertCode}</Bd> <span className="tiny">{p.portalAlertMsg}</span></div>}</td>
                  <td>{p.fromPlace}</td>
                  <td><PartBStatus s={p.status} />{p.status !== 'FILED' && p.lastError && <div className="tiny">{p.lastError}</div>}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      </div>
      <div>
        <h3 className="mb8">Extension log</h3>
        {d.ewb.extensions.length ? (
          <div className="card scroll">
            <table>
              <thead><tr><th>Filed</th><th>From place</th><th>Remaining</th><th>Reason</th><th>Document no.</th><th>New validity</th><th>Filed by</th></tr></thead>
              <tbody>
                {[...d.ewb.extensions].reverse().map((x) => (
                  <tr key={x.filedAt}><td className="num">{fdt(x.filedAt)}</td><td>{x.fromPlace}<div className="tiny">{x.fromState} {x.fromPin}</div></td><td className="num">{x.remainingKm} km</td>
                    <td>{x.reason}<div className="tiny">Code {x.reasonCode}{x.remarks ? ` · ${x.remarks}` : ''}</div></td><td className="num">{x.docNo}</td><td className="num">{fdt(x.newExpiry)}</td><td>{x.filedBy}</td></tr>
                ))}
              </tbody>
            </table>
          </div>
        ) : <p className="tiny">No extensions yet.</p>}
      </div>
    </div>
  );
}

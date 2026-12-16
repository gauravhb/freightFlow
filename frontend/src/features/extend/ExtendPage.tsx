import { useState } from 'react';
import { Link } from 'react-router-dom';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import { api, errMsg } from '../../lib/api';
import { ErrorBox, Loading, toast } from '../../lib/ui';
import { fc, fdt, fe } from '../../lib/format';
import { useNow } from '../../lib/queries';
import type { LogRow, Upcoming } from '../../lib/types';
import { ExtStatus } from '../bookings/common';

const H = 36e5;
const STAGE: Record<string, string> = { road1: 'First mile', terminal: 'At origin terminal', rail: 'On rail', arrived: 'At destination terminal', road2: 'Last mile' };

/** EXT-001..EXT-009: window ±8 h around expiry, engine every 15 min, Run now, log. */
export function ExtendPage() {
  const qc = useQueryClient();
  const now = useNow();
  const [busy, setBusy] = useState(false);
  const up = useQuery({ queryKey: ['upcoming'], queryFn: () => api.get<Upcoming[]>('/api/v1/extensions/upcoming'), refetchInterval: 60_000 });
  const log = useQuery({ queryKey: ['extlog'], queryFn: () => api.get<LogRow[]>('/api/v1/extensions/log') });
  const runNow = async () => {
    setBusy(true);
    try {
      const r = await api.post<{ filed: number }>('/api/v1/extensions/run');
      toast(r.filed ? `Auto-extend filed ${r.filed} extension${r.filed > 1 ? 's' : ''}.` : 'No extensions due right now.');
    } catch (e) { toast(errMsg(e)); } finally { await qc.invalidateQueries(); setBusy(false); }
  };
  const retry = async (id: number) => {
    setBusy(true);
    try { await api.post(`/api/v1/bookings/${id}/ewb/extend`); toast('Extension filed.'); }
    catch (e) { toast(errMsg(e)); } finally { await qc.invalidateQueries(); setBusy(false); }
  };
  const s0 = now - 12 * H, s1 = now + 48 * H;
  const pos = (t: number) => Math.max(0, Math.min(100, ((t - s0) / (s1 - s0)) * 100));
  return (
    <>
      <div className="ph">
        <div><h1>Auto-extend</h1><p className="sub">Every e-Way Bill is extended automatically, 8 hours before to 8 hours after expiry, from the container's current location.</p></div>
        <div className="acts"><button className="sec" onClick={runNow} disabled={busy}>Run now</button></div>
      </div>
      <section className="card scroll">
        {up.isPending ? <Loading /> : up.error ? <ErrorBox e={up.error} /> : (
          <table>
            <thead><tr><th>Container</th><th>Expires</th><th style={{ minWidth: 200 }}>Window <span className="tiny">· black now · red expiry</span></th><th>Status</th></tr></thead>
            <tbody>
              {up.data.map((u) => {
                const x = Date.parse(u.expiresAt);
                return (
                  <tr key={u.bookingId} data-booking={u.bookingId}>
                    <td><Link to={`/bookings/${u.bookingId}`} className="strong num">{fc(u.containerNo)}</Link><div className="tiny num">EWB {fe(u.ewbNo)}</div></td>
                    <td className="num">{fdt(u.expiresAt)}<div className="tiny">{STAGE[u.stage]}</div></td>
                    <td>
                      <div className="wb">
                        <div className="w" style={{ left: `${pos(x - 8 * H)}%`, width: `${pos(x + 8 * H) - pos(x - 8 * H)}%` }} />
                        {x >= s0 && x <= s1 && <div className="x" style={{ left: `${pos(x)}%` }} />}
                        <div className="nw" style={{ left: `${pos(now)}%` }} />
                      </div>
                    </td>
                    <td><ExtStatus u={u} />{u.failure && <> <button className="sec sm" disabled={busy} onClick={() => retry(u.bookingId)}>Retry</button></>}</td>
                  </tr>
                );
              })}
              {!up.data.length && <tr><td colSpan={4} className="tiny">No open e-Way Bills.</td></tr>}
            </tbody>
          </table>
        )}
      </section>
      <section className="card">
        <div className="ch"><h2>Extension log</h2></div>
        <div className="scroll">
          {log.isPending ? <Loading /> : log.error ? <ErrorBox e={log.error} /> : (
            <table>
              <thead><tr><th>Filed</th><th>Container</th><th>From place</th><th>Remaining</th><th>New validity</th><th>Filed by</th></tr></thead>
              <tbody>
                {log.data.map((x) => (
                  <tr key={`${x.bookingId}${x.filedAt}`}><td className="num">{fdt(x.filedAt)}</td>
                    <td><Link to={`/bookings/${x.bookingId}`} className="num">{fc(x.containerNo)}</Link></td>
                    <td>{x.fromPlace}</td><td className="num">{x.remainingKm} km</td><td className="num">{fdt(x.newExpiry)}</td><td>{x.filedBy}</td></tr>
                ))}
                {!log.data.length && <tr><td colSpan={6} className="tiny">No extensions filed yet.</td></tr>}
              </tbody>
            </table>
          )}
        </div>
      </section>
    </>
  );
}

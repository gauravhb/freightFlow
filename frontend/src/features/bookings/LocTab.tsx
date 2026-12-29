import { useState } from 'react';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import { api } from '../../lib/api';
import { Bd, ErrorBox, Loading, Modal, fv, toast } from '../../lib/ui';
import { useNow } from '../../lib/queries';
import type { Detail, LocRow, Places } from '../../lib/types';

/** LOC-007, LOC-008: one row per day, today's latest marked "Not yet committed"; manual entries. */
export function LocTab({ d }: { d: Detail }) {
  const id = d.booking.id;
  const qc = useQueryClient();
  const now = useNow();
  const [add, setAdd] = useState(false);
  const q = useQuery({ queryKey: ['locations', id], queryFn: () => api.get<LocRow[]>(`/api/v1/bookings/${id}/locations`) });
  const places = useQuery({ queryKey: ['places'], queryFn: () => api.get<Places>('/api/v1/places'), staleTime: Infinity, enabled: add });
  const open = d.booking.stage !== 'delivered';
  // datetime-local value in IST for "now"
  const nowIst = new Date(now + 5.5 * 36e5).toISOString().slice(0, 16);
  return (
    <div className="pad" style={{ display: 'grid', gap: 10 }}>
      <div className="fl" style={{ alignItems: 'center' }}>
        <p className="tiny grow">Where the container was each day. Saved every evening at 9 pm (IST) and used as proof for EWB extensions and claims.</p>
        {open && <button className="sec sm" onClick={() => setAdd(true)}>Add location</button>}
      </div>
      {q.isPending ? <Loading /> : q.error ? <ErrorBox e={q.error} /> : (
        <div className="card scroll">
          <table>
            <thead><tr><th>Date</th><th>Where</th><th>What happened</th><th>Source</th><th>EWB showed</th></tr></thead>
            <tbody>
              {q.data.map((r, k) => (
                <tr key={k}>
                  <td className="num">{r.day}{!r.committed && <div className="tiny">Not yet committed · saves 9 pm</div>}</td>
                  <td className="strong">{r.place}</td>
                  <td>
                    {r.note ? r.note.replace(/ · FNR \d+/, '') : <span className="tiny">—</span>}
                    {r.time && <div className="tiny num">{r.time}</div>}
                    {r.correction && <div className="tiny">{r.correction}</div>}
                  </td>
                  <td>{r.source === 'No movement' ? <Bd c="n">No movement</Bd> : r.source}</td>
                  <td>{r.ewbPlace ?? <span className="tiny">—</span>}</td>
                </tr>
              ))}
              {!q.data.length && <tr><td colSpan={5} className="tiny">No locations yet.</td></tr>}
            </tbody>
          </table>
        </div>
      )}
      {add && (
        <Modal title="Add location" okLabel="Add location" onClose={() => setAdd(false)}
          onOk={async (f) => {
            const local = fv(f, 'at');
            const at = local ? new Date(`${local}:00+05:30`).toISOString() : null;
            await api.post(`/api/v1/bookings/${id}/locations`, { place: fv(f, 'place'), state: fv(f, 'state'), pin: fv(f, 'pin'), at, note: fv(f, 'note') });
            await qc.invalidateQueries({ queryKey: ['locations', id] });
            toast('Location added.');
          }}>
          <label>Place<input name="place" placeholder="e.g. Rewari" /></label>
          <div className="fg">
            <label>State<select name="state" defaultValue=""><option value="" disabled>Choose state</option>{places.data?.states.map((s) => <option key={s}>{s}</option>)}</select></label>
            <label>PIN code<input name="pin" inputMode="numeric" maxLength={6} placeholder="6 digits" /></label>
          </div>
          <p className="tiny">State and PIN are sent with EWB extensions filed from this place.</p>
          <label>Time (IST)<input name="at" type="datetime-local" defaultValue={nowIst} /></label>
          <label>Note<input name="note" placeholder="e.g. Driver called, on NH-48" /></label>
        </Modal>
      )}
    </div>
  );
}

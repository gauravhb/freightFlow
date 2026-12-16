import { useState } from 'react';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import { api } from '../../lib/api';
import { ErrorBox, Loading, Modal, fv, toast } from '../../lib/ui';
import { inrPaise } from '../../lib/format';
import type { Charges, Detail } from '../../lib/types';

/** CHG-001..CHG-006: all three legs plus all-in; ground rent per terminal beyond free time. */
export function ChargesTab({ d }: { d: Detail }) {
  const id = d.booking.id;
  const qc = useQueryClient();
  const [edit, setEdit] = useState(false);
  const q = useQuery({ queryKey: ['charges', id, d.booking.stage], queryFn: () => api.get<Charges>(`/api/v1/bookings/${id}/charges`) });
  if (q.isPending) return <Loading />;
  if (q.error) return <ErrorBox e={q.error} />;
  const c = q.data;
  const b = d.booking;
  const road = c.freight.filter((l) => !/rail/i.test(l.label)).reduce((a, l) => a + l.paise, 0);
  const rail = c.freight.find((l) => /rail/i.test(l.label));
  return (
    <div className="pad" style={{ display: 'grid', gap: 14 }}>
      <div className="g4">
        <div className="stat"><small>Door to door</small><b>{c.allIn.amount}</b></div>
        <div className="stat"><small>Road (on LR)</small><b>{inrPaise(road)}</b></div>
        <div className="stat"><small>Rail</small><b>{rail?.amount}</b></div>
        <div className="stat"><small>Ground rent{c.groundRent.some((g) => g.running) ? ' accruing' : ''}</small><b>{c.groundRentTotal.amount}</b></div>
      </div>
      <div className="card scroll">
        <table>
          <thead><tr><th>Leg</th><th>Amount</th><th>Share</th></tr></thead>
          <tbody>
            {c.freight.map((l) => (
              <tr key={l.label}><td>{l.label}</td><td className="num">{l.amount}</td>
                <td><div className="wb" style={{ minWidth: 120 }}><div className="w" style={{ left: 0, width: `${c.allIn.paise ? (l.paise / c.allIn.paise) * 100 : 0}%`, background: 'var(--acc)' }} /></div></td></tr>
            ))}
            <tr><td className="strong">{c.allIn.label}</td><td className="num strong">{c.allIn.amount}</td><td /></tr>
          </tbody>
        </table>
      </div>
      <div>
        <h3 className="mb8">Ground rent <span className="tiny">· free time {c.freeTimeHours} h, {c.ratePerDay} per day after that</span></h3>
        {c.groundRent.length ? (
          <div className="card scroll">
            <table>
              <thead><tr><th>Terminal</th><th>Dwell</th><th>Over free time</th><th>Days charged</th><th>Amount</th></tr></thead>
              <tbody>
                {c.groundRent.map((g) => (
                  <tr key={g.terminal}><td>{g.terminal}{g.running && <div className="tiny">Still at terminal</div>}</td><td className="num">{g.dwellHours} h</td>
                    <td className="num">{g.hoursOver} h</td><td className="num">{g.days}</td><td className="num">{g.amount}</td></tr>
                ))}
                <tr><td colSpan={4} className="strong">Total with ground rent</td><td className="num strong">{c.total.amount}</td></tr>
              </tbody>
            </table>
          </div>
        ) : <p className="tiny">No terminal dwell yet.</p>}
      </div>
      {c.finalised ? <p className="tiny">Charges are final after delivery.</p> : <div><button className="sec sm" onClick={() => setEdit(true)}>Edit freight</button></div>}
      {edit && (
        <Modal title="Edit freight" okLabel="Save and revise LR" onClose={() => setEdit(false)}
          onOk={async (f) => {
            const n = (k: string) => Number(fv(f, k).replace(/[,₹\s]/g, ''));
            await api.put(`/api/v1/bookings/${id}/charges`, { firstMile: n('fm'), rail: n('rail'), lastMile: n('lm') });
            await qc.invalidateQueries();
            toast('Freight updated. The LR has a new revision.');
          }}>
          <p className="tiny">A change to road freight issues a new LR revision.</p>
          <div className="fg">
            <label>First mile ₹<input name="fm" inputMode="numeric" defaultValue={b.freightFirstMilePaise / 100} /></label>
            <label>Rail ₹<input name="rail" inputMode="numeric" defaultValue={b.freightRailPaise / 100} /></label>
            <label>Last mile ₹<input name="lm" inputMode="numeric" defaultValue={b.freightLastMilePaise / 100} /></label>
          </div>
        </Modal>
      )}
    </div>
  );
}

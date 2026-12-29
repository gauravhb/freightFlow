import { useEffect, useState } from 'react';
import { useQuery } from '@tanstack/react-query';
import QRCode from 'qrcode';
import { api } from '../../lib/api';
import { Icon } from '../../lib/icons';
import { ErrorBox, Loading, Modal, toast } from '../../lib/ui';

/** Copies a link, falling back to a prompt where the clipboard is blocked. */
export async function copyLink(url: string, what: string) {
  try { await navigator.clipboard.writeText(url); toast(`${what} copied.`); }
  catch { window.prompt(`Copy the ${what.toLowerCase()}`, url); }
}

export function QrDialog({ url, title, note, onClose }: { url: string; title: string; note: string; onClose: () => void }) {
  return (
    <Modal title={title} okLabel="Copy link" onClose={onClose} onOk={() => copyLink(url, 'Link')}>
      <div style={{ display: 'grid', justifyItems: 'center', gap: 8 }}><Qr url={url} /></div>
      <p className="tiny">{note}</p><p className="tiny num" style={{ wordBreak: 'break-all' }}>{url}</p>
    </Modal>
  );
}
import { fc, fe } from '../../lib/format';
import type { Detail, LrContent, LrInfo } from '../../lib/types';

/** LR-004..LR-010: versions, SUPERSEDED, PDF from the server, print, tracking link. */
export function LrTab({ d }: { d: Detail }) {
  const id = d.booking.id;
  const q = useQuery({ queryKey: ['lr', id, d.lr.currentVersion], queryFn: () => api.get<LrInfo>(`/api/v1/bookings/${id}/lr`) });
  const [sel, setSel] = useState<string | null>(null);
  if (q.isPending) return <Loading />;
  if (q.error) return <ErrorBox e={q.error} />;
  const lr = q.data;
  const v = sel && lr.versions.some((x) => x.version === sel) ? sel : lr.currentVersion;
  const ver = lr.versions.find((x) => x.version === v)!;
  return (
    <div className="pad" style={{ display: 'grid', gap: 14 }}>
      <div className="acts">
        {[...lr.versions].reverse().map((r) => (
          <button key={r.version} className={`pill ${r.version === v ? 'on' : ''}`} onClick={() => setSel(r.version)}>
            v{r.version}{r.superseded ? ' · superseded' : ' · current'}
          </button>
        ))}
        <span style={{ flex: '1 1 0' }} />
        <a className="btn sec sm" href={`/api/v1/bookings/${id}/lr/versions/${v}/pdf`} download><Icon n="down" s={14} />Download PDF</a>
        <button className="sec sm" onClick={() => window.print()}><Icon n="print" s={14} />Print</button>
        <button className="ghost sm" onClick={() => copyLink(d.lrUrl, 'LR link')} data-url={d.lrUrl}><Icon n="link" s={14} />Copy LR link</button>
      </div>
      {ver.changeNote && <p className="tiny">v{ver.version}: {ver.changeNote} · {ver.createdBy}</p>}
      <LrDoc c={ver.content} superseded={ver.superseded} />
    </div>
  );
}

function Qr({ url }: { url: string }) {
  const [src, setSrc] = useState('');
  useEffect(() => { QRCode.toDataURL(url, { margin: 0, width: 208 }).then(setSrc).catch(() => setSrc('')); }, [url]);
  return <div className="qr">{src && <img src={src} alt="QR code with the tracking link" />}</div>;
}

export function LrDoc({ c, superseded }: { c: LrContent; superseded: boolean }) {
  const t = c.tenant;
  const words = t.name.split(' ');
  const mark = (words[0][0] + (words[1]?.[0] ?? '')).toUpperCase();
  const leg = (l: LrContent['firstMile']) => (l.vehicle ? [l.vehicle, `${l.driver ?? ''} · ${l.mobile ?? ''}`] : ['To be assigned', '']);
  const [t1, d1] = leg(c.firstMile), [t2, d2] = leg(c.lastMile);
  const w = (c.container.weightKg / 1000).toFixed(2);
  const sig = { borderTop: '1px solid #999', paddingTop: 4 };
  return (
    <article className="paper" aria-label={`Lorry receipt ${c.lrNo} version ${c.version}`}>
      {superseded && <div className="stamp">SUPERSEDED</div>}
      <div className="lrh">
        <div style={{ display: 'flex', gap: 12, alignItems: 'center' }}>
          <div className="mark" style={{ width: 46, height: 46, fontSize: 16 }}>{mark}</div>
          <div>
            <div style={{ fontSize: 17, fontWeight: 700, color: '#111' }}>{t.name}</div>
            <div className="tiny">GSTIN {t.gstin}{t.address ? ` · ${t.address}` : ''}</div>
            {(t.phone || t.email) && <div className="tiny">{[t.phone, t.email].filter(Boolean).join(' · ')}</div>}
          </div>
        </div>
        <div style={{ textAlign: 'right', whiteSpace: 'nowrap' }}>
          <div style={{ fontWeight: 700, fontSize: 15 }}>LORRY RECEIPT</div>
          <div className="num">{c.lrNo}</div>
          <div className="tiny">Rev v{c.version} · {c.date}</div>
        </div>
      </div>
      <div className="lrg">
        <div className="box"><small>CONSIGNOR</small><b>{c.consignor.name}</b><br />{c.consignor.city}<br />GSTIN {c.consignor.gstin}</div>
        <div className="box"><small>CONSIGNEE</small><b>{c.consignee.name}</b><br />{c.consignee.city}<br />GSTIN {c.consignee.gstin}</div>
        <div className="box" style={{ display: 'flex', gap: 12, justifyContent: 'space-between' }}>
          <div style={{ minWidth: 0 }}><small>TRACK THIS CONSIGNMENT</small>Scan for status and EWB validity.<br />
            <span className="tiny" style={{ wordBreak: 'break-all' }}>{c.trackingUrl.replace(/^https?:\/\//, '')}</span></div>
          <Qr url={c.trackingUrl} />
        </div>
      </div>
      <div className="scroll">
        <table>
          <thead><tr><th>Leg</th><th>From → to</th><th>Truck</th><th>Driver</th></tr></thead>
          <tbody>
            <tr><td><b>Leg 1 · first mile</b></td><td>{c.firstMile.from} → {c.firstMile.to}</td><td>{t1}</td><td>{d1}</td></tr>
            <tr><td><b>Leg 2 · last mile</b></td><td>{c.lastMile.from} → {c.lastMile.to}</td><td>{t2}</td><td>{d2}</td></tr>
          </tbody>
        </table>
      </div>
      <div className="lrg">
        <div className="box"><small>E-WAY BILL</small><b className="num">{fe(c.ewb.no)}</b><br />Valid until {c.ewb.validUntil}</div>
        <div className="box"><small>CONTAINER</small><b className="num">{fc(c.container.no)}</b> · {c.container.size}ft<br />Seal {c.container.seal}</div>
        <div className="box"><small>INVOICE</small><b>{c.invoice.no}</b><br />Declared value {c.invoice.value}</div>
      </div>
      <div className="scroll">
        <table>
          <thead><tr><th>Packages</th><th>Description</th><th>Actual weight</th><th>Charged weight</th><th>Payment</th></tr></thead>
          <tbody><tr><td>{c.packages}</td><td>{c.goods}</td><td>{w} t</td><td>{w} t</td><td><b>{c.paymentMode}</b></td></tr></tbody>
        </table>
      </div>
      <div className="lrg">
        <div className="box"><small>FREIGHT · ROAD</small><b style={{ fontSize: 18 }}>{c.freight.road}</b><div className="tiny">Leg 1 {c.freight.leg1} · Leg 2 {c.freight.leg2}</div></div>
        <div className="box"><small>INSURANCE</small>At owner's risk<br /><small style={{ marginTop: 6 }}>REMARKS</small>—</div>
        <div className="box"><small>TERMS</small><span className="tiny">{c.terms}</span></div>
      </div>
      <div className="lrg" style={{ marginTop: 26 }}>
        <div style={sig} className="tiny">Consignor's signature</div>
        <div style={sig} className="tiny">Driver's signature</div>
        <div style={sig} className="tiny">For {t.name}</div>
      </div>
      <p className="tiny" style={{ marginTop: 14, textAlign: 'right' }}>Powered by FreightFlow</p>
    </article>
  );
}

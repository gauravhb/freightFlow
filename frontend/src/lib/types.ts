// Shapes returned by the backend (see web/*Controller.java).
export type StageKey = 'road1' | 'terminal' | 'rail' | 'arrived' | 'road2' | 'delivered';
export const STAGES: StageKey[] = ['road1', 'terminal', 'rail', 'arrived', 'road2', 'delivered'];

export interface Me { user: { name: string; username: string; role: string }; tenant: { name: string; gstin: string; code: string }; now: string }

export interface Row {
  id: number; bookingNo: string; containerNo: string; containerSize: string; invoiceNo: string; ewbNo: string;
  lrNo: string; lrVersion: string; rrNo: string | null; fnr: string | null; originTerminal: string; destTerminal: string;
  originCity: string; destCity: string; consignor: string; consignee: string; stage: StageKey; stageLabel: string;
  ewbExpiresAt: string; open: boolean; createdAt: string;
}

export interface Booking {
  id: number; bookingNo: string; stage: StageKey; ewbNo: string; invoiceNo: string; invoiceDate: string; invoiceValuePaise: number;
  consignorName: string; consignorGstin: string; consignorCity: string; consigneeName: string; consigneeGstin: string; consigneeCity: string;
  goods: string; hsn: string; packages: number; distanceKm: number; originTerminal: string; destTerminal: string;
  firstMileKm: number; railKm: number; lastMileKm: number; containerNo: string; containerSize: string; sealNo: string;
  grossWeightKg: number; paymentMode: string; freightFirstMilePaise: number; freightRailPaise: number; freightLastMilePaise: number;
  fmVehicle: string; fmDriver: string; fmDriverMobile: string; lmVehicle: string | null; lmDriver: string | null; lmDriverMobile: string | null;
  gateInAt: string | null; railLinkedAt: string | null; arrivedAt: string | null; gateOutAt: string | null; deliveredAt: string | null;
  podReceivedBy: string | null; podNote: string | null; rakeId: number | null; trackingToken: string; createdAt: string;
}

export interface Ewb { id: number; ewbNo: string; generatedAt: string; expiresAt: string; distanceKm: number; autoExtend: boolean; status: string }
export interface PartB { id: number; leg: string; mode: string; ref: string; fromPlace: string; status: string; attempts: number; lastError: string | null; nextTryAt: string | null; createdAt: string; filedAt: string | null; filedBy: string }
export interface Extension { filedAt: string; fromPlace: string; remainingKm: number; reason: string; oldExpiry: string; newExpiry: string; filedBy: string; gspRef: string }
export interface Upcoming { bookingId: number; containerNo: string; ewbNo: string; stage: StageKey; expiresAt: string; windowOpens: string; windowCloses: string; windowOpen: boolean; autoExtend: boolean; status: string; statusTone: string; failure: string | null }
export interface Rake { id: number; rrNo: string; fnr: string; fromStation: string; toStation: string; departedAt: string | null; eta: string | null; status: string; lastStation: string | null; lastEventAt: string | null; arrivedAt: string | null; createdAt: string }
export interface RakeEvent { station: string; type: string; at: string }
export interface Exc { key: string; type: 'PARTB' | 'EXTFAIL' | 'DWELL'; title: string; tone: string; action: string; bookingId: number; bookingNo: string; containerNo: string; detail: string; since: string }

export interface Detail {
  booking: Booking; stageLabel: string; trackingUrl: string;
  lr: { lrNo: string; currentVersion: string };
  ewb: { ewb: Ewb; partB: PartB[]; extensions: Extension[]; status: Upcoming | null };
  rail: { rake: Rake; events: RakeEvent[] } | null;
  exceptions: Exc[];
}

export interface EwbInfo {
  ewbNo: string; generatedAt: string; validUntil: string; distanceKm: number; transporterGstin: string; transporterName: string;
  consignor: { name: string; gstin: string; city: string }; consignee: { name: string; gstin: string; city: string };
  invoiceNo: string; invoiceDate: string; invoiceValuePaise: number; goods: string; hsn: string; packages: number;
}

export interface LrLeg { from: string; to: string; vehicle: string | null; driver: string | null; mobile: string | null }
export interface LrContent {
  lrNo: string; version: string; date: string;
  tenant: { name: string; gstin: string; address: string; phone: string; email: string };
  consignor: { name: string; gstin: string; city: string }; consignee: { name: string; gstin: string; city: string };
  firstMile: LrLeg; lastMile: LrLeg; ewb: { no: string; validUntil: string };
  container: { no: string; size: string; seal: string; weightKg: number }; invoice: { no: string; value: string };
  goods: string; packages: number; paymentMode: string; freight: { road: string; leg1: string; leg2: string };
  terms: string; trackingUrl: string;
}
export interface LrVersion { version: string; createdAt: string; createdBy: string; changeNote: string; superseded: boolean; content: LrContent }
export interface LrInfo { lrNo: string; currentVersion: string; versions: LrVersion[] }

export interface LocRow { day: string; place: string; source: string; time: string; note: string | null; committed: boolean; correction: string | null }

export interface Line { label: string; paise: number; amount: string }
export interface GroundRent { terminal: string; dwellHours: number; hoursOver: number; days: number; paise: number; amount: string; running: boolean }
export interface Charges { freight: Line[]; allIn: Line; groundRent: GroundRent[]; groundRentTotal: Line; total: Line; freeTimeHours: number; ratePerDay: string; finalised: boolean }

export interface TrackerRow { bookingId: number; containerNo: string; ewbNo: string; invoiceNo: string; rrNo: string; fnr: string; fromStation: string; toStation: string; lastStation: string | null; lastEventAt: string | null; eta: string | null; status: 'Running' | 'Arrived' }
export interface LogRow { bookingId: number; containerNo: string; filedAt: string; fromPlace: string; remainingKm: number; newExpiry: string; filedBy: string }

export interface Summary {
  now: string; inTransit: number; expiring24h: number; windowsOpen: number; needAttention: number;
  byStage: Record<string, number>; stageLabels: Record<string, string>; topExceptions: Exc[]; expiringSoon: Upcoming[];
}

export interface Settings {
  lrTerms: string; freeTimeHours: number; groundRentPerDayPaise: number; digestTime: string; alertEmails: string;
  loginPasswordEnabled: boolean; loginOtpEnabled: boolean; gspProvider: string; gspMode: string; gspCredentialsSupplied: boolean; autoExtendDefault: boolean;
}

export interface PublicView {
  tenantName: string; lrNo: string; headline: string; lastSeen: string | null; steps: { name: string; state: string }[];
  containerNo: string; fromCity: string; toCity: string; deliveryLabel: string; deliveryDate: string; ewbValidUntil: string;
  updates: { time: string; text: string; place: string }[];
}

export interface Tenant { id: number; code: string; name: string; gstin: string; address: string; phone: string; email: string; lrPrefix: string; serviceLine: string }
export interface SettingsResp { tenant: Tenant; settings: Settings }

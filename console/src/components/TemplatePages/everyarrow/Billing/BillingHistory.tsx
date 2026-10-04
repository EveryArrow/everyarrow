import { useRef } from 'react';
import { useCustomEventListener } from 'react-custom-events';
import {
  type EveryArrowGridColumn,
  type EveryArrowGridHandle,
} from '../../../EveryArrowGrid';
import { EADataWindow } from '../../../EADataWindow';

interface BillingHistoryRow {
  invoice_id: string;
  purchased_at: string;
  description: string;
  payment_status: string;
  amount: number;
  created_at: string;
  updated_at: string;
  [field: string]: unknown;
}

const rows: BillingHistoryRow[] = [
  {
    invoice_id: 'INV001',
    purchased_at: '2025-01-15',
    description: 'Monthly Subscription',
    payment_status: 'Paid',
    amount: 50,
    created_at: '2025-01-01',
    updated_at: '2025-01-15',
  },
  {
    invoice_id: 'INV002',
    purchased_at: '2025-01-20',
    description: 'Annual Plan Upgrade',
    payment_status: 'Unpaid',
    amount: 500,
    created_at: '2025-01-10',
    updated_at: '2025-01-20',
  },
  {
    invoice_id: 'INV003',
    purchased_at: '2025-01-22',
    description: 'Add-On Service',
    payment_status: 'Pending',
    amount: 100,
    created_at: '2025-01-18',
    updated_at: '2025-01-22',
  },
];

const columns: EveryArrowGridColumn<BillingHistoryRow>[] = [
  { field: 'invoice_id', title: 'Invoice', minWidth: 120 },
  { field: 'purchased_at', title: 'Purchased', type: 'date', minWidth: 130 },
  { field: 'description', title: 'Description', minWidth: 220 },
  { field: 'payment_status', title: 'Payment Status', minWidth: 140 },
  { field: 'amount', title: 'Amount', type: 'number', align: 'right' },
  { field: 'created_at', title: 'Created', type: 'date', minWidth: 130 },
  { field: 'updated_at', title: 'Updated', type: 'date', minWidth: 130 },
];

export default function BillingHistory() {
  const gridRef = useRef<EveryArrowGridHandle | null>(null);
  useCustomEventListener('onBillingGridRefresh', () =>
    gridRef.current?.redraw()
  );

  return (
    <section className="bg-white text-slate-900 p-4">
    <h1 className="text-xl font-semibold">Billing History</h1>
    <p role="note" className="my-3">Sample data only — this screen is not connected to billing records.</p>
    <EADataWindow
      ref={gridRef}
      ariaLabel="Billing history"
      data={rows}
      columns={columns}
      getRowId={(row) => row.invoice_id}
      pagination={{ pageSize: 10, pageSizes: [5, 10, 20] }}
      responsive="scroll"
    />
    </section>
  );
}

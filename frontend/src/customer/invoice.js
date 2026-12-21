import { jsPDF } from 'jspdf';

// Builds the bill as a real PDF in the browser and downloads it. The numbers come from the order the
// server returned (server-calculated), not from anything typed in the page.
// Standard PDF fonts have no ₹ glyph, so amounts are written as "Rs.".
const rs = v => `Rs. ${Number(v || 0).toFixed(2)}`;

export function downloadInvoice({ order, restaurantName, customer, address }) {
  const doc = new jsPDF({ unit: 'pt', format: 'a4' });
  const W = doc.internal.pageSize.getWidth();
  const left = 48;
  const right = W - 48;
  let y = 56;

  doc.setFillColor(226, 61, 61);
  doc.rect(0, 0, W, 8, 'F');
  doc.setFont('helvetica', 'bold');
  doc.setFontSize(22);
  doc.setTextColor(226, 61, 61);
  doc.text('Tomato', left, y);
  doc.setFontSize(11);
  doc.setTextColor(31, 36, 51);
  doc.text('TAX INVOICE', right, y, { align: 'right' });
  y += 18;
  doc.setFont('helvetica', 'normal');
  doc.setFontSize(9);
  doc.setTextColor(107, 113, 128);
  doc.text('Food delivery, tracked live  |  Bengaluru  |  demo project', left, y);

  y += 34;
  doc.setTextColor(31, 36, 51);
  doc.setFontSize(10);
  const meta = [
    ['Invoice no.', `TOM-${order.id.slice(0, 8).toUpperCase()}`],
    ['Order id', order.id],
    ['Order date', new Date(order.created_at).toLocaleString('en-IN')],
    ['Payment', order.paid ? `Paid${order.paid_at ? ' on ' + new Date(order.paid_at).toLocaleString('en-IN') : ''}` : 'Not paid'],
    ['Status', order.status.replaceAll('_', ' ').toLowerCase()],
  ];
  meta.forEach(([k, v]) => {
    doc.setFont('helvetica', 'bold'); doc.text(k, left, y);
    doc.setFont('helvetica', 'normal'); doc.text(String(v), left + 90, y);
    y += 16;
  });

  y += 10;
  doc.setFont('helvetica', 'bold');
  doc.text('Sold by', left, y);
  doc.text('Bill to', W / 2, y);
  y += 15;
  doc.setFont('helvetica', 'normal');
  doc.text(restaurantName || 'Restaurant', left, y);
  doc.text(customer?.name || 'Customer', W / 2, y);
  y += 14;
  doc.setTextColor(107, 113, 128);
  doc.text(customer?.phone || '', W / 2, y);
  if (address) {
    y += 14;
    doc.text(doc.splitTextToSize(`${address.line}, ${address.area}, Bengaluru`, right - W / 2), W / 2, y);
  }
  doc.setTextColor(31, 36, 51);

  y += 34;
  doc.setFillColor(247, 244, 241);
  doc.rect(left, y - 14, right - left, 22, 'F');
  doc.setFont('helvetica', 'bold');
  doc.text('Item', left + 8, y);
  doc.text('Qty', right - 190, y, { align: 'right' });
  doc.text('Price', right - 100, y, { align: 'right' });
  doc.text('Amount', right - 8, y, { align: 'right' });
  y += 22;
  doc.setFont('helvetica', 'normal');
  order.items.forEach(i => {
    doc.text(i.name, left + 8, y);
    doc.text(String(i.quantity), right - 190, y, { align: 'right' });
    doc.text(rs(i.unit_price), right - 100, y, { align: 'right' });
    doc.text(rs(i.line_total), right - 8, y, { align: 'right' });
    y += 18;
  });

  y += 8;
  doc.setDrawColor(238, 232, 227);
  doc.line(left, y, right, y);
  y += 20;
  const rows = [['Item total', rs(order.subtotal ?? order.total)]];
  if (Number(order.discount) > 0) rows.push([`Discount${order.coupon_code ? ` (${order.coupon_code})` : ''}`, `- ${rs(order.discount)}`]);
  rows.push(['Delivery fee', rs(order.delivery_fee)]);
  rows.push(['GST & charges (5%)', rs(order.taxes)]);
  rows.forEach(([k, v]) => {
    doc.text(k, right - 220, y);
    doc.text(v, right - 8, y, { align: 'right' });
    y += 17;
  });
  y += 4;
  doc.setFillColor(226, 61, 61);
  doc.rect(right - 230, y - 14, 230, 26, 'F');
  doc.setTextColor(255, 255, 255);
  doc.setFont('helvetica', 'bold');
  doc.setFontSize(12);
  doc.text(order.paid ? 'Total paid' : 'Total due', right - 220, y + 3);
  doc.text(rs(order.total), right - 8, y + 3, { align: 'right' });

  doc.setTextColor(107, 113, 128);
  doc.setFont('helvetica', 'normal');
  doc.setFontSize(8.5);
  doc.text('This is a computer-generated invoice for a demo application. Amounts are calculated by the server.',
    left, doc.internal.pageSize.getHeight() - 40);

  doc.save(`Tomato-bill-${order.id.slice(0, 8).toUpperCase()}.pdf`);
}

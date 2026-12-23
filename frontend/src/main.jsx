import React from 'react';
import { createRoot } from 'react-dom/client';
import 'leaflet/dist/leaflet.css';
import './customer/customer.css';
import './admin/admin.css';
import './rider/rider.css';
import './phone-frame.css';
import CustomerApp from './customer/CustomerApp.jsx';
import AdminApp from './admin/AdminApp.jsx';
import PhoneFrame from './PhoneFrame.jsx';

// Port 5174 (npm run app) shows the app inside a phone frame; the frame loads the same app in an iframe.
const phoneShell = import.meta.env.VITE_SHELL === 'phone' && window.self === window.top;
// /admin (and the old /ops) -> admin dashboard; everything else -> the customer food app.
const isAdmin = /^\/(admin|ops)(\/|$)/.test(window.location.pathname);
document.body.style.margin = '0';
createRoot(document.getElementById('root')).render(phoneShell ? <PhoneFrame /> : isAdmin ? <AdminApp /> : <CustomerApp />);

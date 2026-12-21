import React from 'react';
import { createRoot } from 'react-dom/client';
import 'leaflet/dist/leaflet.css';
import './styles.css';
import './customer/customer.css';
import OpsApp from './ops/OpsApp.jsx';
import CustomerApp from './customer/CustomerApp.jsx';
import PhoneFrame from './PhoneFrame.jsx';
import './phone-frame.css';

// Port 5174 (npm run app) shows the app inside a phone frame; the frame loads the same app in an iframe.
const phoneShell = import.meta.env.VITE_SHELL === 'phone' && window.self === window.top;
// /ops -> admin dashboard, everything else -> the customer food app.
const isOps = window.location.pathname.startsWith('/ops');
const root = createRoot(document.getElementById('root'));
root.render(phoneShell ? <PhoneFrame /> : isOps ? <OpsApp /> : <CustomerApp />);

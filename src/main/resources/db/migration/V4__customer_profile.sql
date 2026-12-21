-- Profile set up after the first OTP login: name, optional email, default delivery address, food preference.
-- users.lat / users.lng (already there) hold the address coordinates; orders use them as the drop point.
ALTER TABLE users
    ADD COLUMN address_label        text CHECK (address_label IN ('Home', 'Work', 'Other')),
    ADD COLUMN address_line         text,
    ADD COLUMN address_area         text,
    ADD COLUMN food_pref            text CHECK (food_pref IN ('VEG', 'NON_VEG', 'ANY')),
    ADD COLUMN profile_completed_at timestamptz;

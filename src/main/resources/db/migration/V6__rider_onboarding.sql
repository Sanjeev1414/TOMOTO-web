-- Step 15: delivery partners can sign up in the app (phone + OTP), like customers.
-- automated = the 15 seeded demo riders that DemoAutomation drives. Riders who sign up in the app are real
-- people: is_demo = true (they serve app orders, never the graders' orders) but automated = false.
ALTER TABLE riders ADD COLUMN automated boolean NOT NULL DEFAULT false;
UPDATE riders SET automated = true WHERE is_demo;

CREATE TABLE rider_profiles (
    rider_id       uuid PRIMARY KEY REFERENCES riders (id),
    vehicle_type   text        NOT NULL CHECK (vehicle_type IN ('BIKE', 'SCOOTER', 'EV', 'CYCLE')),
    vehicle_number text,                    -- null for a cycle
    licence_number text,                    -- null for a cycle; only the last 4 characters are ever returned
    work_area      text        NOT NULL,
    created_at     timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT motor_vehicle_has_papers CHECK (vehicle_type = 'CYCLE' OR (vehicle_number IS NOT NULL AND licence_number IS NOT NULL))
);

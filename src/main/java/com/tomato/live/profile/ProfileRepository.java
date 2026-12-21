package com.tomato.live.profile;

import com.tomato.live.profile.ProfileDtos.Address;
import com.tomato.live.profile.ProfileDtos.Profile;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

@Repository
public class ProfileRepository {

    private final JdbcClient jdbc;

    public ProfileRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<Profile> find(UUID userId) {
        return jdbc.sql("""
                        SELECT id, role, name, phone, email, lat, lng, address_label, address_line, address_area,
                               food_pref, profile_completed_at IS NOT NULL AS complete
                        FROM users WHERE id = :id""")
                .param("id", userId)
                .query((rs, n) -> new Profile(
                        rs.getObject("id", UUID.class),
                        rs.getString("role").toLowerCase(Locale.ROOT),
                        rs.getString("name"),
                        rs.getString("phone"),
                        rs.getString("email"),
                        rs.getString("address_line") == null ? null : new Address(rs.getString("address_label"),
                                rs.getString("address_line"), rs.getString("address_area"),
                                rs.getObject("lat", Double.class), rs.getObject("lng", Double.class)),
                        rs.getString("food_pref"),
                        rs.getBoolean("complete")))
                .optional();
    }

    /** One UPDATE; the unique index on users.email rejects an email another account uses. */
    public void save(UUID userId, String name, String email, Address address, String foodPref) {
        jdbc.sql("""
                        UPDATE users SET name = :name, email = :email, lat = :lat, lng = :lng,
                               address_label = :label, address_line = :line, address_area = :area, food_pref = :pref,
                               profile_completed_at = COALESCE(profile_completed_at, now())
                        WHERE id = :id""")
                .param("name", name).param("email", email)
                .param("lat", address.lat()).param("lng", address.lng())
                .param("label", address.label()).param("line", address.line()).param("area", address.area())
                .param("pref", foodPref).param("id", userId)
                .update();
    }
}

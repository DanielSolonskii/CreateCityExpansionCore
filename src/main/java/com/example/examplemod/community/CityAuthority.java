package com.example.examplemod.community;
import com.example.examplemod.city.*;
import java.util.UUID;
/** Existing city roles, explicit capabilities. Ordinals 0..3 retain their original meaning. */
public final class CityAuthority {
    private CityAuthority(){}
    public static boolean finance(City c,UUID id){return c!=null&&(c.isAdmin(id)||role(c,id)==CityMember.Role.TREASURER);}
    public static boolean review(City c,UUID id){return c!=null&&(c.isAdmin(id)||role(c,id)==CityMember.Role.ENGINEER);}
    public static CityMember.Role role(City c,UUID id){return c==null||c.getMember(id)==null?null:c.getMember(id).getRole();}
    public static boolean canManageMember(City city, UUID actor, UUID target) {
        return city != null && actor != null && target != null && !actor.equals(target)
                && city.isAdmin(actor) && city.hasPrimaryMember(target) && !city.isOwner(target);
    }

    public static boolean assign(City city, UUID actor, UUID target, CityMember.Role next) {
        return canManageMember(city, actor, target) && next != null
                && next != CityMember.Role.OWNER && next != CityMember.Role.OPERATOR_MANAGER;
    }
}

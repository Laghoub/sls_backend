package com.ecole.gestion_scolaire.excellence;

import static com.ecole.gestion_scolaire.excellence.ExcellenceSupport.*;
import java.util.*;

/** Validates podium order without arbitrarily resolving equal scores. */
final class ExcellencePodium {
    private ExcellencePodium() {}
    static Map<String,Object> select(List<Map<String,Object>> ranking,String cycle,String idKey,Object id,Set<Object> chosen) {
        long best=ranking.stream()
            .filter(r->cycle.equals(r.get("cycle_code"))&&r.get("rank") instanceof Number&&!chosen.contains(r.get(idKey)))
            .mapToLong(r->((Number)r.get("rank")).longValue()).min().orElse(Long.MAX_VALUE);
        var row=ranking.stream()
            .filter(r->cycle.equals(r.get("cycle_code"))&&id.equals(r.get(idKey))&&!chosen.contains(id)
                &&r.get("rank") instanceof Number n&&n.longValue()==best)
            .findFirst().orElseThrow(()->error(org.springframework.http.HttpStatus.BAD_REQUEST,"PODIUM_RANK_OR_ELIGIBILITY_INVALID"));
        chosen.add(id);
        return row;
    }
}

package de.withfriends;

import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import org.bukkit.NamespacedKey;

/**
 * An advancement with several parts, such as the biomes of "Adventuring Time".
 *
 * @param parts      what has to be done. Each part lists the criteria of which any one is enough
 * @param partsKnown false if the server does not tell which criteria belong together. Every
 *                   criterion counts as a part then, although one of them may be enough
 */
record Goal(NamespacedKey key, List<List<String>> parts, boolean partsKnown) {

    /** Unfinished ones first, those closest to done on top. */
    static final Comparator<Standing> CLOSEST_FIRST = Comparator.comparing(Standing::finished)
            .thenComparing(Comparator.comparingDouble(Standing::share).reversed())
            .thenComparingInt(standing -> standing.missing().size())
            .thenComparing(standing -> standing.goal().key().asString());

    /** How far somebody is who has these criteria. */
    Standing standing(Collection<String> awarded) {
        Set<String> had = Set.copyOf(awarded);
        return new Standing(this, parts.stream().filter(part -> Collections.disjoint(part, had)).toList());
    }

    /** Whether a criterion completes a part, that is whether no other one has done that before. */
    boolean completesPart(String criterion, Collection<String> awarded) {
        return parts.stream().filter(part -> part.contains(criterion))
                .anyMatch(part -> part.stream().noneMatch(other -> !other.equals(criterion) && awarded.contains(other)));
    }

    record Standing(Goal goal, List<List<String>> missing) {
        int total() {
            return goal.parts().size();
        }

        int done() {
            return total() - missing.size();
        }

        boolean finished() {
            return missing.isEmpty();
        }

        double share() {
            return (double) done() / total();
        }

        /**
         * Whether the advancement really needs several parts. If the server does not tell, it shows as
         * soon as somebody has a part: with one of several the advancement is either done, or not.
         */
        boolean needsSeveral(boolean advancementDone) {
            return goal.partsKnown() || done() > 0 && advancementDone == finished();
        }
    }
}

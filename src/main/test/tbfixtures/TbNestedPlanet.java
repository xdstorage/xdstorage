package tbfixtures;

import io.github.xdstorage.annotations.XdStorageObjectId;
import io.github.xdstorage.annotations.XdStorageParentObject;

/**
 * TRUSTBDY/AGELIFE-57: the nested child — its {@code class:} spelling lands inside the
 * parent's fragment (the finding's shape: the child owns no {@code data/} directory of
 * its own and no structure stem). The {@code @XdStorageParentObject} back-link makes the
 * field graph MUTUAL (parent &rarr; child &rarr; parent) — the closure walk must
 * terminate on it (the visited set), and the shape is the supported save form (the
 * foreignkeys fixtures).
 */
public class TbNestedPlanet {

    @XdStorageObjectId
    private String id;

    private String name;

    @XdStorageParentObject
    private TbNestedGalaxy galaxy;

    public TbNestedPlanet() { }
    public TbNestedPlanet(final String id, final String name) {
        this.id = id;
        this.name = name;
    }

    public String getId() { return id; }
    public void setId(String v) { id = v; }
    public String getName() { return name; }
    public void setName(String v) { name = v; }
    public TbNestedGalaxy getGalaxy() { return galaxy; }
    public void setGalaxy(TbNestedGalaxy v) { galaxy = v; }
}

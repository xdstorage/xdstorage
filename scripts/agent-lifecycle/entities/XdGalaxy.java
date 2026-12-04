package entities;

import io.github.xdstorage.XdStoragePolicy;
import io.github.xdstorage.annotations.XdStorageAutoSave;
import io.github.xdstorage.annotations.XdStorageObjectId;
import io.github.xdstorage.annotations.XdStorageObjectPolicy;

import java.util.ArrayList;
import java.util.List;

/** AGELIFE (docs/tasks/2.2.0/57): the galaxy — the agent-authored universe root. */
@XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsClassObjects)
public class XdGalaxy {

    @XdStorageObjectId
    private String id;

    private String name;
    private long ageMillis;

    @XdStorageAutoSave
    private List<XdPlanet> planets = new ArrayList<>();

    public String getId() { return id; }
    public void setId(String v) { id = v; }
    public String getName() { return name; }
    public void setName(String v) { name = v; }
    public long getAgeMillis() { return ageMillis; }
    public void setAgeMillis(long v) { ageMillis = v; }
    public List<XdPlanet> getPlanets() { return planets; }
    public void setPlanets(List<XdPlanet> v) { planets = v; }
    public void addPlanet(XdPlanet p) {
        if (planets == null) planets = new ArrayList<>();
        planets.add(p);
    }
}

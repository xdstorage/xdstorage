package entities;

import io.github.xdstorage.annotations.XdStorageAutoSave;
import io.github.xdstorage.annotations.XdStorageObjectId;

import java.util.ArrayList;
import java.util.List;

/** AGELIFE (docs/tasks/2.2.0/57): the planet — exercises the scalar/nested mix. */
public class XdPlanet {

    @XdStorageObjectId
    private String id;

    private String name;
    private double mass;
    private int radiusKm;
    private String discoveryDate;

    private List<XdMoon> moons = new ArrayList<>();

    public String getId() { return id; }
    public void setId(String v) { id = v; }
    public String getName() { return name; }
    public void setName(String v) { name = v; }
    public double getMass() { return mass; }
    public void setMass(double v) { mass = v; }
    public int getRadiusKm() { return radiusKm; }
    public void setRadiusKm(int v) { radiusKm = v; }
    public String getDiscoveryDate() { return discoveryDate; }
    public void setDiscoveryDate(String v) { discoveryDate = v; }
    public List<XdMoon> getMoons() { return moons; }
    public void setMoons(List<XdMoon> v) { moons = v; }
    public void addMoon(XdMoon m) { moons.add(m); }
}

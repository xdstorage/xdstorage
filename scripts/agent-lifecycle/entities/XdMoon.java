package entities;

import io.github.xdstorage.annotations.XdStorageObjectId;

/** AGELIFE (docs/tasks/2.2.0/57): the moon — the long-composition value exercises
 * task 40's line-safe scalar form. */
public class XdMoon {

    @XdStorageObjectId
    private String id;

    private String name;
    private int radiusKm;
    private String composition;

    public String getId() { return id; }
    public void setId(String v) { id = v; }
    public String getName() { return name; }
    public void setName(String v) { name = v; }
    public int getRadiusKm() { return radiusKm; }
    public void setRadiusKm(int v) { radiusKm = v; }
    public String getComposition() { return composition; }
    public void setComposition(String v) { composition = v; }
}

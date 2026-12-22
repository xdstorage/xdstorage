package io.github.xdstorage.model;

import io.github.xdstorage.XdStoragePolicy;
import io.github.xdstorage.annotations.*;
import io.github.xdstorage.idgeneration.XdStorageIdGeneratorType;
import io.github.xdstorage.index.XdStorageIndexType;

@XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsClassObjects)
@XdStorageObjectIdIndexType(indexType = XdStorageIndexType.BTree)
public class DocumentParagraphEntry {

    @XdStorageObjectId
    @XdStorageObjectFieldProperties(idGeneratorType = XdStorageIdGeneratorType.DATABASE_GENERATOR)
    private Long id;

    private String title;

    private String body;

    /** 82 BLOB: the paragraph's illustration — the bytes live in the content-addressed
     *  side file (blobs/&lt;sha256&gt;), the record YAML carries the hash. The herb
     *  portrait, the card picture, the rune glyph — one image per paragraph. */
    @XdStorageBlob
    private byte[] image;

    /** The image's MIME type (image/png, image/jpeg) — the annotation's mimeType is
     *  a per-field static hint; the real content varies per record. */
    private String imageMime;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public String getTitle() {
        return title;
    }

    public void setTitle(String title) {
        this.title = title;
    }

    public String getBody() {
        return body;
    }

    public void setBody(String body) {
        this.body = body;
    }

    public byte[] getImage() {
        return image;
    }

    public void setImage(byte[] image) {
        this.image = image;
    }

    public String getImageMime() {
        return imageMime;
    }

    public void setImageMime(String imageMime) {
        this.imageMime = imageMime;
    }
}

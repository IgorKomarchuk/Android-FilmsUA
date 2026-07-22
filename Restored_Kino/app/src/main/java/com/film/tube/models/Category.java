package com.film.tube.models;

import com.film.tube.Constant;
import java.io.Serializable;

public class Category implements Serializable {

    private String cid;

    public String getCid() {
        return cid;
    }

    public void setCid(Object cid) {
        this.cid = String.valueOf(cid);
    }
    public long video_count;

    public String category_name;
    public String name;
    
    public String category_image;
    public String image;

    public String getDisplayName() {
        return category_name != null ? category_name : name;
    }

    public String getDisplayImage() {
        String img = category_image != null && !category_image.isEmpty() ? category_image : image;
        if (img != null && !img.startsWith("http")) {
            return Constant.IMG_BASE_URL + img;
        }
        return img;
    }

}

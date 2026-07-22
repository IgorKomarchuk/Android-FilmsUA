package com.film.tube.rest;

import com.film.tube.callbacks.CallbackAds;
import com.film.tube.callbacks.CallbackCategories;
import com.film.tube.callbacks.CallbackListVideo;

import retrofit2.Call;
import retrofit2.http.GET;
import retrofit2.http.Query;

public interface RestApi {

    @GET("api/api.php?x=get_videos")
    Call<CallbackListVideo> getVideos(
            @Query("api_key") String api_key,
            @Query("page") int page,
            @Query("count") int count,
            @Query("sort") String sort
    );

    @GET("api/api.php?x=get_category_index")
    Call<CallbackCategories> getCategories(
            @Query("api_key") String api_key
    );

    @GET("api/api.php?x=get_search_results")
    Call<CallbackListVideo> getSearch(
            @Query("api_key") String api_key,
            @Query("search") String search,
            @Query("page") int page,
            @Query("count") int count
    );

    @GET("api/api.php?x=get_ads")
    Call<CallbackAds> getAds(
            @Query("api_key") String api_key
    );

}

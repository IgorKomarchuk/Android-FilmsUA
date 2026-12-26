package com.film.tube;

import static org.junit.Assert.*;
import java.io.IOException;
import java.security.*;
import java.util.*;
import java.nio.charset.StandardCharsets;
import org.junit.BeforeClass;
import org.junit.Test;

public class CatalogFilesTest {
    private static KeyPair pair;
    private static final long NOW = 1797510000000L;
    private static final String ITEM = "{\"vid\":\"b\",\"title\":\"Film\",\"url\":\"https://youtu.be/dQw4w9WgXcQ\",\"type\":\"youtube\",\"cat_id\":\"5\",\"date_time\":\"2024-01-01T00:00:00.000Z\"}";
    @BeforeClass public static void init() throws Exception {
        KeyPairGenerator g = KeyPairGenerator.getInstance("RSA");
        g.initialize(2048);
        pair = g.generateKeyPair();
    }
    private static byte[] data(String s) { return s.getBytes(StandardCharsets.UTF_8); }
    private byte[] manifest(byte[] part, int count) {
        String hash = CatalogFiles.hash(part);
        return data("{\"schema\":1,\"generatedAt\":" + NOW + ",\"version\":\""+hash+"\",\"movieCount\":"+count
                +",\"categories\":[{\"cid\":\"5\",\"category_name\":\"Drama\"}],\"shards\":[{\"file\":\""
                +hash+".json\",\"sha256\":\""+hash+"\",\"count\":"+count+",\"bytes\":"+part.length+"}]}");
    }
    private byte[] sign(byte[] raw) throws Exception {
        Signature s = Signature.getInstance("SHA256withRSA");
        s.initSign(pair.getPrivate()); s.update(raw); return s.sign();
    }
    private CatalogSnapshot load(byte[] part,int count,boolean seed) throws Exception {
        byte[] raw = manifest(part,count);
        return CatalogFiles.open(raw,sign(raw),pair.getPublic(),0,NOW,seed,(name,limit)->part);
    }
    @Test public void indexedByIdAndGenreAndSortedNewestFirst() throws Exception {
        byte[] part = data("["+ITEM+","+ITEM.replace("\"b\"","\"a\"").replace("2024-","2026-")+"]");
        CatalogSnapshot c=load(part,2,false);
        assertEquals("a", c.movies.get(0).vid);
        assertEquals(2,c.genre("5").size());
        assertEquals("Drama",c.find("b").category_name);
        assertTrue(c.genre("unknown").isEmpty()); assertNull(c.find("missing"));
        assertFalse(c.isSeed()); assertTrue(load(part,2,true).isSeed());
    }
    @Test public void rejectsTamperedBeforeLoadingShardsAndRefusesRollback() throws Exception {
        byte[] raw=manifest(data("["+ITEM+"]"),1),sig=sign(raw);
        CatalogFiles.Source untouched=(n,l)->{throw new AssertionError("untrusted path");};
        assertThrows(IOException.class,()->CatalogFiles.open(raw,sig,pair.getPublic(),NOW+1,NOW,false,untouched));
        sig[0]^=1;
        assertThrows(IOException.class,()->CatalogFiles.open(raw,sig,pair.getPublic(),0,NOW,false,untouched));
    }
    @Test public void corruptOrMissingShardIsNeverCommitted() throws Exception {
        byte[] p=data("["+ITEM+"]"),m=manifest(p,1),s=sign(m);
        assertThrows(IOException.class,()->CatalogFiles.open(m,s,pair.getPublic(),0,NOW,false,(n,l)->new byte[p.length]));
        assertThrows(IOException.class,()->CatalogFiles.open(m,s,pair.getPublic(),0,NOW,false,(n,l)->{throw new IOException("429");}));
        assertThrows(IOException.class,()->load(p,2,false));
    }
    @Test public void rejectsDuplicateIdsUnknownGenreAndInvalidLinks() {
        assertThrows(IOException.class,()->load(data("["+ITEM+","+ITEM+"]"),2,false));
        assertThrows(IOException.class,()->load(data("["+ITEM.replace("\"5\"","\"12\"")+"]"),1,false));
        assertThrows(IOException.class,()->load(data("["+ITEM.replace("https://","file://")+"]"),1,false));
    }
    @Test public void validLocalBytesAvoidRepeatedNetworkTraffic() throws Exception {
        byte[] p=data("["+ITEM+"]"); String name=CatalogFiles.hash(p)+".json";
        assertSame(p,CatalogFiles.reuse(name,p.length,(n,l)->p,(n,l)->{throw new AssertionError();}));
        assertSame(p,CatalogFiles.reuse(name,p.length,(n,l)->new byte[p.length],(n,l)->p));
        assertThrows(IOException.class,()->CatalogFiles.reuse(name,p.length,(n,l)->null,(n,l)->data("bad")));
    }
}

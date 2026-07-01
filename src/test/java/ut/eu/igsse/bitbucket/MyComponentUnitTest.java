package ut.eu.igsse.bitbucket;

import org.junit.Test;
import eu.igsse.bitbucket.api.MyPluginComponent;
import eu.igsse.bitbucket.impl.MyPluginComponentImpl;

import static org.junit.Assert.assertEquals;

public class MyComponentUnitTest {
    @Test
    public void testMyName() {
        MyPluginComponent component = new MyPluginComponentImpl(null);
        assertEquals("names do not match!", "myComponent", component.getName());
    }
}
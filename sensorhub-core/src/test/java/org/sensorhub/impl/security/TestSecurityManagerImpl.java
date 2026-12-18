/***************************** BEGIN LICENSE BLOCK ***************************

The contents of this file are subject to the Mozilla Public License, v. 2.0.
If a copy of the MPL was not distributed with this file, You can obtain one
at http://mozilla.org/MPL/2.0/.

Software distributed under the License is distributed on an "AS IS" basis,
WITHOUT WARRANTY OF ANY KIND, either express or implied. See the License
for the specific language governing rights and limitations under the License.

******************************* END LICENSE BLOCK ***************************/

package org.sensorhub.impl.security;

import static org.junit.Assert.*;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import javax.servlet.ServletRequest;
import javax.servlet.ServletResponse;
import org.eclipse.jetty.security.Authenticator;
import org.eclipse.jetty.server.Authentication;
import org.eclipse.jetty.server.Authentication.User;
import org.junit.Before;
import org.junit.Test;
import org.sensorhub.api.ISensorHub;
import org.sensorhub.api.security.IAuthorizer;
import org.sensorhub.api.security.IPermission;
import org.sensorhub.api.security.ITokenValidator;
import org.sensorhub.api.security.IUserInfo;
import org.sensorhub.api.security.IUserRegistry;


/**
 * Unit tests for {@link SecurityManagerImpl}: registration rules of the
 * pluggable security components (authenticator, token validator, user
 * registry, authorizer), delegation through the dynamic wrappers, and the
 * module permission registry.
 */
public class TestSecurityManagerImpl
{
    static final long SHORT_TIMEOUT = 200L;

    SecurityManagerImpl secMgr;


    @Before
    public void setup()
    {
        // the constructor only reads the module registry, which these tests don't use
        secMgr = new SecurityManagerImpl(stub(ISensorHub.class, "hub"));
    }


    /* ---------------------------------------------------------------------
     * Access control flag
     * --------------------------------------------------------------------- */

    @Test
    public void testAccessControlDisabledByDefault()
    {
        assertFalse(secMgr.isAccessControlEnabled());
    }


    @Test
    public void testAccessControlNeedsUserRegistryAndAuthorizer()
    {
        var registry = newUserRegistry();
        IAuthorizer authz = (u, p) -> true;

        secMgr.registerUserRegistry(registry);
        assertFalse(secMgr.isAccessControlEnabled());

        secMgr.registerAuthorizer(authz);
        assertTrue(secMgr.isAccessControlEnabled());

        secMgr.unregisterUserRegistry(registry);
        assertFalse(secMgr.isAccessControlEnabled());
    }


    /* ---------------------------------------------------------------------
     * Token validator (new)
     * --------------------------------------------------------------------- */

    @Test
    public void testTokenValidatorDelegatesSingleArg()
    {
        var user = newUser("alice");
        var validator = new FakeTokenValidator(user);
        secMgr.registerTokenValidator(validator);

        var result = secMgr.getTokenValidator().validateToken("tok1");

        assertSame(user, result);
        assertEquals(List.of("tok1"), validator.tokens);
        assertEquals(1, validator.singleArgCalls);
        assertNull(validator.lastOnExpiry);
    }


    @Test
    public void testTokenValidatorDelegatesWithExpiryCallback()
    {
        var user = newUser("alice");
        var validator = new FakeTokenValidator(user);
        secMgr.registerTokenValidator(validator);
        Runnable onExpiry = () -> {};

        var result = secMgr.getTokenValidator().validateToken("tok2", onExpiry);

        assertSame(user, result);
        assertEquals(List.of("tok2"), validator.tokens);
        assertEquals(0, validator.singleArgCalls);
        assertSame(onExpiry, validator.lastOnExpiry);
    }


    @Test
    public void testTokenValidatorPropagatesNullResult()
    {
        secMgr.registerTokenValidator(new FakeTokenValidator(null));
        assertNull(secMgr.getTokenValidator().validateToken("bad"));
    }


    @Test
    public void testTokenValidatorPropagatesException()
    {
        ITokenValidator failing = (token, onExpiry) -> {
            throw new SecurityException("invalid token");
        };
        secMgr.registerTokenValidator(failing);

        var ex = assertThrows(SecurityException.class,
            () -> secMgr.getTokenValidator().validateToken("x"));
        assertEquals("invalid token", ex.getMessage());
    }


    @Test
    public void testRegisterTokenValidatorTwiceFails()
    {
        var first = new FakeTokenValidator(null);
        secMgr.registerTokenValidator(first);

        var ex = assertThrows(IllegalStateException.class,
            () -> secMgr.registerTokenValidator(new FakeTokenValidator(null)));
        assertTrue(ex.getMessage().contains("already registered"));

        // first one is still in place
        assertSame(first, secMgr.tokenValidator.delegate.get());
    }


    @Test
    public void testRegisterSameTokenValidatorTwiceFails()
    {
        var validator = new FakeTokenValidator(null);
        secMgr.registerTokenValidator(validator);
        assertThrows(IllegalStateException.class, () -> secMgr.registerTokenValidator(validator));
    }


    @Test
    public void testUnregisterOtherTokenValidatorFails()
    {
        var registered = new FakeTokenValidator(null);
        secMgr.registerTokenValidator(registered);

        var ex = assertThrows(IllegalStateException.class,
            () -> secMgr.unregisterTokenValidator(new FakeTokenValidator(null)));
        assertTrue(ex.getMessage().contains("can only unregister itself"));

        assertSame(registered, secMgr.tokenValidator.delegate.get());
    }


    @Test
    public void testUnregisterTokenValidatorWhenNoneRegisteredFails()
    {
        assertThrows(IllegalStateException.class,
            () -> secMgr.unregisterTokenValidator(new FakeTokenValidator(null)));
    }


    @Test
    public void testTokenValidatorWrapperFailsAfterUnregister()
    {
        var validator = new FakeTokenValidator(newUser("alice"));
        secMgr.registerTokenValidator(validator);
        var wrapper = secMgr.getTokenValidator();

        secMgr.unregisterTokenValidator(validator);

        var ex = assertThrows(IllegalStateException.class, () -> wrapper.validateToken("tok"));
        assertTrue(ex.getMessage().contains("No Token Validator"));
        assertThrows(IllegalStateException.class, () -> wrapper.validateToken("tok", () -> {}));
        assertTrue(validator.tokens.isEmpty());
    }


    @Test
    public void testTokenValidatorCanBeSwappedBehindWrapper()
    {
        var alice = newUser("alice");
        var bob = newUser("bob");
        var first = new FakeTokenValidator(alice);
        var second = new FakeTokenValidator(bob);

        secMgr.registerTokenValidator(first);
        var wrapper = secMgr.getTokenValidator();
        assertSame(alice, wrapper.validateToken("t"));

        secMgr.unregisterTokenValidator(first);
        secMgr.registerTokenValidator(second);

        // the reference obtained earlier now routes to the new implementation
        assertSame(bob, wrapper.validateToken("t"));
        assertSame(wrapper, secMgr.getTokenValidator());
        assertEquals(1, first.tokens.size());
        assertEquals(1, second.tokens.size());
    }


    @Test
    public void testGetTokenValidatorReturnsWrapperNotDelegate()
    {
        var validator = new FakeTokenValidator(null);
        secMgr.registerTokenValidator(validator);

        var returned = secMgr.getTokenValidator();
        assertNotSame(validator, returned);
        assertTrue(returned instanceof SecurityManagerImpl.TokenValidatorWrapper);
    }


    @Test(timeout = 5000)
    public void testGetTokenValidatorWaitsForLateRegistration() throws Exception
    {
        var user = newUser("late");
        var registrar = new Thread(() -> {
            sleep(300);
            secMgr.registerTokenValidator(new FakeTokenValidator(user));
        });
        registrar.start();

        // blocks until the other thread registers an implementation
        var wrapper = secMgr.getTokenValidator();
        assertSame(user, wrapper.validateToken("t"));
        registrar.join();
    }


    @Test(timeout = 5000)
    public void testGetTokenValidatorTimesOut()
    {
        var shortTimeoutMgr = new SecurityManagerImpl(stub(ISensorHub.class, "hub"), SHORT_TIMEOUT);

        long t0 = System.currentTimeMillis();
        var ex = assertThrows(IllegalStateException.class, () -> shortTimeoutMgr.getTokenValidator());
        long elapsed = System.currentTimeMillis() - t0;

        assertTrue(ex.getMessage().contains("before timeout"));
        assertTrue("returned before timeout: " + elapsed + "ms", elapsed >= SHORT_TIMEOUT);
    }


    /* ---------------------------------------------------------------------
     * Timeout configuration
     * --------------------------------------------------------------------- */

    @Test
    public void testDefaultTimeout()
    {
        assertEquals(10000L, secMgr.timeout);
    }


    @Test
    public void testCustomTimeout()
    {
        assertEquals(1234L, new SecurityManagerImpl(stub(ISensorHub.class, "hub"), 1234L).timeout);
    }


    /* ---------------------------------------------------------------------
     * Authenticator
     * --------------------------------------------------------------------- */

    @Test
    public void testAuthenticatorDelegates() throws Exception
    {
        var auth = new FakeAuthenticator("BEARER");
        secMgr.registerAuthenticator(auth);

        var wrapper = secMgr.getAuthenticator();
        assertNotSame(auth, wrapper);
        assertEquals("BEARER", wrapper.getAuthMethod());

        wrapper.prepareRequest(null);
        wrapper.validateRequest(null, null, true);
        wrapper.secureResponse(null, null, false, null);
        wrapper.setConfiguration(null);
        assertEquals(
            List.of("getAuthMethod", "prepareRequest", "validateRequest:true", "secureResponse:false", "setConfiguration"),
            auth.calls);
    }


    @Test
    public void testRegisterAuthenticatorTwiceFails()
    {
        secMgr.registerAuthenticator(new FakeAuthenticator("A"));
        assertThrows(IllegalStateException.class,
            () -> secMgr.registerAuthenticator(new FakeAuthenticator("B")));
    }


    @Test
    public void testUnregisterOtherAuthenticatorFails()
    {
        secMgr.registerAuthenticator(new FakeAuthenticator("A"));
        assertThrows(IllegalStateException.class,
            () -> secMgr.unregisterAuthenticator(new FakeAuthenticator("A")));
    }


    @Test
    public void testAuthenticatorCanBeSwappedBehindWrapper()
    {
        var first = new FakeAuthenticator("A");
        secMgr.registerAuthenticator(first);
        var wrapper = secMgr.getAuthenticator();

        secMgr.unregisterAuthenticator(first);
        assertThrows(IllegalStateException.class, wrapper::getAuthMethod);

        secMgr.registerAuthenticator(new FakeAuthenticator("B"));
        assertEquals("B", wrapper.getAuthMethod());
    }


    @Test(timeout = 5000)
    public void testGetAuthenticatorWaitsForLateRegistration() throws Exception
    {
        var registrar = new Thread(() -> {
            sleep(300);
            secMgr.registerAuthenticator(new FakeAuthenticator("LATE"));
        });
        registrar.start();

        assertEquals("LATE", secMgr.getAuthenticator().getAuthMethod());
        registrar.join();
    }


    @Test(timeout = 5000)
    public void testGetAuthenticatorTimesOut()
    {
        var shortTimeoutMgr = new SecurityManagerImpl(stub(ISensorHub.class, "hub"), SHORT_TIMEOUT);

        long t0 = System.currentTimeMillis();
        var ex = assertThrows(IllegalStateException.class, () -> shortTimeoutMgr.getAuthenticator());
        long elapsed = System.currentTimeMillis() - t0;

        assertTrue(ex.getMessage().contains("before timeout"));
        assertTrue("returned before timeout: " + elapsed + "ms", elapsed >= SHORT_TIMEOUT);
    }


    @Test
    public void testAuthenticatorAndTokenValidatorAreIndependent()
    {
        secMgr.registerAuthenticator(new FakeAuthenticator("A"));
        assertNull(secMgr.tokenValidator.delegate.get());

        secMgr.registerTokenValidator(new FakeTokenValidator(null));
        assertNotNull(secMgr.authenticator.delegate.get());
    }


    /* ---------------------------------------------------------------------
     * User registry
     * --------------------------------------------------------------------- */

    @Test
    public void testGetUserRegistryWhenNoneRegisteredFails()
    {
        assertThrows(IllegalStateException.class, () -> secMgr.getUserRegistry());
        assertThrows(IllegalStateException.class, () -> secMgr.getUserInfo("alice"));
    }


    @Test
    public void testGetUserInfoLooksUpRegistry()
    {
        var alice = newUser("alice");
        var registry = newUserRegistry(alice);
        secMgr.registerUserRegistry(registry);

        assertSame(registry, secMgr.getUserRegistry());
        assertSame(alice, secMgr.getUserInfo("alice"));
        assertNull(secMgr.getUserInfo("nobody"));
    }


    @Test
    public void testRegisterUserRegistryTwiceFails()
    {
        secMgr.registerUserRegistry(newUserRegistry());
        assertThrows(IllegalStateException.class, () -> secMgr.registerUserRegistry(newUserRegistry()));
    }


    @Test
    public void testUnregisterOtherUserRegistryFails()
    {
        var registry = newUserRegistry();
        secMgr.registerUserRegistry(registry);
        assertThrows(IllegalStateException.class, () -> secMgr.unregisterUserRegistry(newUserRegistry()));
        assertSame(registry, secMgr.getUserRegistry());
    }


    /* ---------------------------------------------------------------------
     * Authorizer
     * --------------------------------------------------------------------- */

    @Test
    public void testIsAuthorizedWhenNoneRegisteredFails()
    {
        assertThrows(IllegalStateException.class, () -> secMgr.isAuthorized(newUser("alice"), null));
    }


    @Test
    public void testIsAuthorizedDelegates()
    {
        var alice = newUser("alice");
        var seen = new AtomicReference<IUserInfo>();
        secMgr.registerAuthorizer((user, path) -> {
            seen.set(user);
            return "alice".equals(user.getId());
        });

        assertTrue(secMgr.isAuthorized(alice, null));
        assertSame(alice, seen.get());
        assertFalse(secMgr.isAuthorized(newUser("bob"), null));
    }


    @Test
    public void testRegisterAuthorizerTwiceFails()
    {
        secMgr.registerAuthorizer((u, p) -> true);
        assertThrows(IllegalStateException.class, () -> secMgr.registerAuthorizer((u, p) -> false));
    }


    @Test
    public void testUnregisterOtherAuthorizerFails()
    {
        IAuthorizer authz = (u, p) -> true;
        secMgr.registerAuthorizer(authz);
        assertThrows(IllegalStateException.class, () -> secMgr.unregisterAuthorizer((u, p) -> true));

        secMgr.unregisterAuthorizer(authz);
        assertThrows(IllegalStateException.class, () -> secMgr.isAuthorized(newUser("a"), null));
    }


    /* ---------------------------------------------------------------------
     * Module permissions
     * --------------------------------------------------------------------- */

    @Test
    public void testModulePermissionsRegisterAndLookup()
    {
        var p1 = newPermission("mod1");
        var p2 = newPermission("mod2");
        secMgr.registerModulePermissions(p1);
        secMgr.registerModulePermissions(p2);

        assertSame(p1, secMgr.getModulePermissions("mod1"));
        assertSame(p2, secMgr.getModulePermissions("mod2"));
        assertNull(secMgr.getModulePermissions("mod3"));
    }


    @Test
    public void testModulePermissionsKeepInsertionOrder()
    {
        var names = List.of("c", "a", "b");
        for (var n: names)
            secMgr.registerModulePermissions(newPermission(n));

        var actual = new ArrayList<String>();
        for (var p: secMgr.getAllModulePermissions())
            actual.add(p.getName());
        assertEquals(names, actual);
    }


    @Test
    public void testModulePermissionsReplacedBySameName()
    {
        secMgr.registerModulePermissions(newPermission("mod1"));
        var replacement = newPermission("mod1");
        secMgr.registerModulePermissions(replacement);

        assertSame(replacement, secMgr.getModulePermissions("mod1"));
        assertEquals(1, secMgr.getAllModulePermissions().size());
    }


    @Test
    public void testUnregisterModulePermissions()
    {
        secMgr.registerModulePermissions(newPermission("mod1"));
        // removal is by name, so a different instance with the same name works
        secMgr.unregisterModulePermissions(newPermission("mod1"));

        assertNull(secMgr.getModulePermissions("mod1"));
        assertTrue(secMgr.getAllModulePermissions().isEmpty());
    }


    @Test
    public void testWildcardModulePermissions()
    {
        var perm = secMgr.getModulePermissions(IPermission.WILDCARD);
        assertTrue(perm instanceof WildcardPermission);
        assertEquals("All Modules", perm.getLabel());
    }


    @Test
    public void testAllModulePermissionsIsUnmodifiable()
    {
        secMgr.registerModulePermissions(newPermission("mod1"));
        var all = secMgr.getAllModulePermissions();
        assertThrows(UnsupportedOperationException.class, () -> all.clear());
        assertThrows(UnsupportedOperationException.class, () -> all.add(newPermission("x")));
    }


    /* ---------------------------------------------------------------------
     * Fakes and helpers
     * --------------------------------------------------------------------- */

    static class FakeTokenValidator implements ITokenValidator
    {
        final IUserInfo result;
        final List<String> tokens = new ArrayList<>();
        int singleArgCalls;
        Runnable lastOnExpiry;

        FakeTokenValidator(IUserInfo result)
        {
            this.result = result;
        }

        @Override
        public IUserInfo validateToken(String token)
        {
            singleArgCalls++;
            tokens.add(token);
            return result;
        }

        @Override
        public IUserInfo validateToken(String token, Runnable onExpiry)
        {
            tokens.add(token);
            lastOnExpiry = onExpiry;
            return result;
        }
    }


    static class FakeAuthenticator implements Authenticator
    {
        final String method;
        final List<String> calls = new ArrayList<>();

        FakeAuthenticator(String method)
        {
            this.method = method;
        }

        @Override
        public void setConfiguration(AuthConfiguration configuration)
        {
            calls.add("setConfiguration");
        }

        @Override
        public String getAuthMethod()
        {
            calls.add("getAuthMethod");
            return method;
        }

        @Override
        public void prepareRequest(ServletRequest request)
        {
            calls.add("prepareRequest");
        }

        @Override
        public Authentication validateRequest(ServletRequest request, ServletResponse response, boolean mandatory)
        {
            calls.add("validateRequest:" + mandatory);
            return null;
        }

        @Override
        public boolean secureResponse(ServletRequest request, ServletResponse response, boolean mandatory, User validatedUser)
        {
            calls.add("secureResponse:" + mandatory);
            return true;
        }
    }


    static IUserInfo newUser(String id)
    {
        return stub(IUserInfo.class, "user:" + id, Map.of("getId", id));
    }


    static IPermission newPermission(String name)
    {
        return stub(IPermission.class, "perm:" + name, Map.of("getName", name));
    }


    /* user registry backed by a HashMap: Map methods go to the map, others return null */
    static IUserRegistry newUserRegistry(IUserInfo... users)
    {
        var map = new HashMap<String, IUserInfo>();
        for (var u: users)
            map.put(u.getId(), u);

        return (IUserRegistry)Proxy.newProxyInstance(
            TestSecurityManagerImpl.class.getClassLoader(),
            new Class<?>[] {IUserRegistry.class},
            (proxy, method, args) -> {
                switch (method.getName())
                {
                    case "toString": return "userRegistry";
                    case "hashCode": return System.identityHashCode(proxy);
                    case "equals": return proxy == args[0];
                }
                if (method.getDeclaringClass() == Map.class)
                    return method.invoke(map, args);
                return null;
            });
    }


    static <T> T stub(Class<T> type, String name)
    {
        return stub(type, name, Map.of());
    }


    /* proxy returning fixed values by method name, null otherwise; identity-based equality */
    @SuppressWarnings("unchecked")
    static <T> T stub(Class<T> type, String name, Map<String, Object> returns)
    {
        return (T)Proxy.newProxyInstance(
            TestSecurityManagerImpl.class.getClassLoader(),
            new Class<?>[] {type},
            (proxy, method, args) -> {
                switch (method.getName())
                {
                    case "toString": return name;
                    case "hashCode": return System.identityHashCode(proxy);
                    case "equals": return proxy == args[0];
                    default: return returns.get(method.getName());
                }
            });
    }


    static void sleep(long millis)
    {
        try { Thread.sleep(millis); }
        catch (InterruptedException e) { Thread.currentThread().interrupt(); }
    }
}

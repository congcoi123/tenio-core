/*
The MIT License

Copyright (c) 2016-2027 kong <congcoi123@gmail.com>

Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in
all copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN
THE SOFTWARE.
*/

package com.tenio.core.fixture.injector.qualifiedfactory;

import com.tenio.core.bootstrap.annotation.Autowired;
import com.tenio.core.bootstrap.annotation.AutowiredAcceptNull;
import com.tenio.core.bootstrap.annotation.AutowiredQualifier;
import com.tenio.core.bootstrap.annotation.Bean;
import com.tenio.core.bootstrap.annotation.BeanFactory;
import com.tenio.core.bootstrap.annotation.Component;

/** Interface-returning factories must retain runtime class and name qualifier semantics. */
public final class QualifiedFactoryFixtures {

  /**
   * Fixture contract for service in {@code QualifiedFactoryFixtures}.
   */
  public interface Service {
  }

  /**
   * Fixture contract for alias service in {@code QualifiedFactoryFixtures}.
   */
  public interface AliasService extends Service {
  }

  /**
   * Fixture contract for null service in {@code QualifiedFactoryFixtures}.
   */
  public interface NullService {
  }

  /**
   * Carries {@code value} for {@code QualifiedFactoryFixtures}.
   */
  public record ServiceImpl(String value) implements AliasService {
  }

  /**
   * Carries {@code value} for {@code QualifiedFactoryFixtures}.
   */
  public record OtherService(String value) implements Service {
  }

  /**
   * Fixture null service impl type used by {@code QualifiedFactoryFixtures}.
   */
  public static class NullServiceImpl implements NullService {
  }

  /**
   * Test factory used by {@code QualifiedFactoryFixtures}, with {@code defaultService}, {@code namedService}, {@code
   * otherService} operations.
   */
  @BeanFactory
  public static class Factory {
    private final ServiceImpl shared = new ServiceImpl("default");

    @Bean
    public Service defaultService() {
      return shared;
    }

    @Bean("chosen")
    public Service namedService() {
      return new ServiceImpl("named");
    }

    @Bean("other")
    public Service otherService() {
      return new OtherService("other");
    }

    @Bean
    public NullService absentService() {
      return null;
    }

    @Bean(profile = "ambiguous")
    public AliasService equalButDistinctService() {
      return new ServiceImpl("default");
    }

    @Bean(profile = "same-instance")
    public AliasService aliasOfSameService() {
      return shared;
    }
  }

  /**
   * Test matching consumer carrying {@code defaultService}, {@code namedService}, {@code wrongClass}, {@code
   * absentService}, {@code incompatibleContract} for {@code QualifiedFactoryFixtures}.
   */
  @Component(profile = "matches")
  public static class MatchingConsumer {
    @Autowired
    @AutowiredQualifier(clazz = ServiceImpl.class)
    public Service defaultService;

    @Autowired
    @AutowiredQualifier(clazz = ServiceImpl.class, name = "chosen")
    public Service namedService;

    @AutowiredAcceptNull
    @AutowiredQualifier(clazz = OtherService.class)
    public Service wrongClass;

    @AutowiredAcceptNull
    @AutowiredQualifier(clazz = NullServiceImpl.class)
    public NullService absentService;

    @AutowiredAcceptNull
    @AutowiredQualifier(clazz = ServiceImpl.class)
    public NullService incompatibleContract;
  }

  /**
   * Test wrong class consumer carrying {@code service} for {@code QualifiedFactoryFixtures}.
   */
  @Component(profile = "wrong-class")
  public static class WrongClassConsumer {
    @Autowired
    @AutowiredQualifier(clazz = OtherService.class)
    public Service service;
  }

  /**
   * Test wrong name consumer carrying {@code service} for {@code QualifiedFactoryFixtures}.
   */
  @Component(profile = "wrong-name")
  public static class WrongNameConsumer {
    @Autowired
    @AutowiredQualifier(clazz = ServiceImpl.class, name = "other")
    public Service service;
  }

  /**
   * Test missing name consumer carrying {@code service} for {@code QualifiedFactoryFixtures}.
   */
  @Component(profile = "missing-name")
  public static class MissingNameConsumer {
    @Autowired
    @AutowiredQualifier(clazz = ServiceImpl.class, name = "missing")
    public Service service;
  }

  /**
   * Test required null consumer carrying {@code service} for {@code QualifiedFactoryFixtures}.
   */
  @Component(profile = "required-null")
  public static class RequiredNullConsumer {
    @Autowired
    @AutowiredQualifier(clazz = NullServiceImpl.class)
    public NullService service;
  }

  /**
   * Test aliased consumer carrying {@code service} for {@code QualifiedFactoryFixtures}.
   */
  @Component(profile = {"ambiguous", "same-instance"})
  public static class AliasedConsumer {
    @Autowired
    @AutowiredQualifier(clazz = ServiceImpl.class)
    public Service service;
  }

  private QualifiedFactoryFixtures() {
  }
}

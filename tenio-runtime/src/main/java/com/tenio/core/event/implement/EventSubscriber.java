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

package com.tenio.core.event.implement;

import com.tenio.core.configuration.define.ServerEvent;
import com.tenio.core.event.Subscriber;

/**
 * Represents a mapping between a server event and its corresponding subscriber.
 * This class provides an immutable container for event-subscriber pairs, ensuring
 * thread-safe access to event handling logic.
 *
 * <p>Key features:
 * <ul>
 *   <li>Immutable event-subscriber mapping</li>
 *   <li>Thread-safe access</li>
 *   <li>Event and subscriber retrieval</li>
 * </ul>
 *
 * <p>Note: This class is thread-safe and can be safely shared between multiple threads.
 * Create each mapping using the constructor.
 *
 * @see ServerEvent
 * @see Subscriber
 * @since 0.3.0
 */
public final class EventSubscriber {

  private final ServerEvent serverEvent;

  private final Subscriber subscriber;

  /**
   * Initialization.
   *
   * @param serverEvent the {@link ServerEvent} that should be subscribed
   * @param subscriber the corresponding {@link Subscriber} for the event
   */
  public EventSubscriber(ServerEvent serverEvent, Subscriber subscriber) {
    this.serverEvent = serverEvent;
    this.subscriber = subscriber;
  }


  /**
   * Retrieves a server event that is subscribed.
   *
   * @return {@link ServerEvent} that is subscribed
   */
  public ServerEvent getEvent() {
    return serverEvent;
  }

  /**
   * Retrieves a server event subscriber.
   *
   * @return an instance of {@link Subscriber} for the server event
   */
  public Subscriber getSubscriber() {
    return subscriber;
  }
}
